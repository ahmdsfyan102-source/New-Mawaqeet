package com.example

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.NoteEntity
import com.example.ui.screens.notes.DrawingPoint
import com.example.ui.screens.notes.DrawingStroke
import com.example.ui.screens.notes.InlineFormatToggle
import com.example.ui.screens.notes.InlineSpanEngine
import com.example.ui.screens.notes.InlineTextSpan
import com.example.ui.screens.notes.NoteBlock
import com.example.ui.screens.notes.NoteChecklistItem
import com.example.ui.screens.notes.NoteDocument
import com.example.ui.screens.notes.NoteRichMetadata
import com.example.ui.screens.notes.NoteSecurity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotesKeepRedesignTest {

    @Test
    fun `titleless long Arabic and mixed English note round trips intact`() {
        val mixedText = buildString {
            append("ملاحظة عربية مستمرة بدون عنوان مع مصطلحات English مثل Google Keep و Room DB.\n")
            repeat(60) { idx ->
                append("السطر رقم $idx: حفظ تلقائي محلي دون إنترنت — Offline First.\n")
            }
        }.trimEnd()

        val doc = NoteDocument(blocks = listOf(NoteBlock.TextBlock(id = "t1", text = mixedText)))
        val entity = NoteEntity(
            id = 1L,
            title = "",
            content = doc.toPlainTextProjection(),
            richSpansJson = doc.toJson()
        )

        val restored = NoteDocument.fromNoteEntity(entity)
        assertEquals("", entity.title)
        assertEquals(1, restored.blocks.size)
        val tb = restored.blocks.first() as NoteBlock.TextBlock
        assertEquals(mixedText, tb.text)
        assertEquals(mixedText, restored.toPlainTextProjection())
    }

    @Test
    fun `inline formatting applies strictly to selected range and leaves neighbors unstyled`() {
        val text = "بداية النص كلمة مميزة ونهاية النص"
        val word = "كلمة مميزة"
        val selStart = text.indexOf(word)
        val selEnd = selStart + word.length

        var spans = emptyList<InlineTextSpan>()
        spans = InlineSpanEngine.toggleFormatOnRange(spans, selStart, selEnd, text.length, InlineFormatToggle.BOLD)
        spans = InlineSpanEngine.toggleFormatOnRange(spans, selStart, selEnd, text.length, InlineFormatToggle.ITALIC)
        spans = InlineSpanEngine.toggleFormatOnRange(spans, selStart, selEnd, text.length, InlineFormatToggle.UNDERLINE)
        spans = InlineSpanEngine.toggleFormatOnRange(spans, selStart, selEnd, text.length, InlineFormatToggle.STRIKETHROUGH)
        spans = InlineSpanEngine.applyColorOnRange(spans, selStart, selEnd, text.length, "FFB3261E")
        spans = InlineSpanEngine.applyHighlightOnRange(spans, selStart, selEnd, text.length, "66FFE57F")

        // Before and after selection MUST remain completely unstyled
        val beforeStyles = InlineSpanEngine.activeStylesInRange(spans, 0, selStart, text.length)
        val insideStyles = InlineSpanEngine.activeStylesInRange(spans, selStart, selEnd, text.length)
        val afterStyles = InlineSpanEngine.activeStylesInRange(spans, selEnd, text.length, text.length)

        assertFalse(beforeStyles.bold)
        assertFalse(beforeStyles.italic)
        assertFalse(afterStyles.bold)
        assertFalse(afterStyles.underline)

        assertTrue(insideStyles.bold)
        assertTrue(insideStyles.italic)
        assertTrue(insideStyles.underline)
        assertTrue(insideStyles.strikethrough)
        assertEquals("FFB3261E", insideStyles.colorHex)
        assertEquals("66FFE57F", insideStyles.highlightHex)

        // Collapsed cursor selection reports NO active styles (toolbar hidden)
        val collapsed = InlineSpanEngine.activeStylesInRange(spans, selStart, selStart, text.length)
        assertFalse(collapsed.bold)
        assertFalse(collapsed.italic)
        assertEquals("", collapsed.colorHex)

        // Partial coverage reports bold = false so toolbar toggle behaves predictably
        val wider = InlineSpanEngine.activeStylesInRange(spans, 0, selEnd, text.length)
        assertFalse(wider.bold)

        // Verify AnnotatedString outputs Compose SpanStyle on exact range
        val annotated = InlineSpanEngine.toAnnotatedString(text, spans)
        assertEquals(1, annotated.spanStyles.size)
        val st = annotated.spanStyles.first()
        assertEquals(selStart, st.start)
        assertEquals(selEnd, st.end)
        assertEquals(FontWeight.Bold, st.item.fontWeight)
        assertEquals(FontStyle.Italic, st.item.fontStyle)
        assertEquals(TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough)), st.item.textDecoration)
        assertEquals(Color(0xFFB3261E), st.item.color)
        assertEquals(Color(0x66FFE57F), st.item.background)

        // Toggle BOLD off on same range leaves italic/underline/strikethrough intact
        val afterBoldOff = InlineSpanEngine.toggleFormatOnRange(spans, selStart, selEnd, text.length, InlineFormatToggle.BOLD)
        val updatedStyles = InlineSpanEngine.activeStylesInRange(afterBoldOff, selStart, selEnd, text.length)
        assertFalse(updatedStyles.bold)
        assertTrue(updatedStyles.italic)
        assertTrue(updatedStyles.underline)
        assertTrue(updatedStyles.strikethrough)

        // CLEAR removes all styles strictly in range
        val cleared = InlineSpanEngine.toggleFormatOnRange(afterBoldOff, selStart, selEnd, text.length, InlineFormatToggle.CLEAR)
        assertTrue(cleared.isEmpty())
    }

    @Test
    fun `adjustForTextChange shifts Arabic spans accurately on insert and delete`() {
        val initial = "مرحبا بالعالم الجميل"
        val target = "بالعالم"
        val start = initial.indexOf(target)
        val end = start + target.length
        val spans = listOf(InlineTextSpan(start = start, end = end, bold = true))

        // Insert prefix before the span
        val prefixed = "يا " + initial
        val shiftedRight = InlineSpanEngine.adjustForTextChange(spans, initial, prefixed)
        val r = shiftedRight.single()
        assertEquals(target, prefixed.substring(r.start, r.end))

        // Delete prefix before the span
        val backToOriginal = InlineSpanEngine.adjustForTextChange(shiftedRight, prefixed, initial)
        val b = backToOriginal.single()
        assertEquals(target, initial.substring(b.start, b.end))

        // Append after span leaves span untouched
        val appended = initial + " جداً"
        val unchanged = InlineSpanEngine.adjustForTextChange(spans, initial, appended)
        val u = unchanged.single()
        assertEquals(start, u.start)
        assertEquals(end, u.end)

        // Insert a new word right AFTER span end: style must NOT bleed onto the new word
        val afterBoundary = "مرحبا بالعالم الرائع الجميل"
        val boundaryEdit = InlineSpanEngine.adjustForTextChange(spans, initial, afterBoundary)
        val be = boundaryEdit.single()
        assertEquals(start, be.start)
        assertEquals(end, be.end)
        assertEquals(target, afterBoundary.substring(be.start, be.end))

        // Insert letters strictly INSIDE span: span MUST expand to cover the edited word
        val interiorExpanded = "مرحبا بالعااالم الجميل"
        val innerEdit = InlineSpanEngine.adjustForTextChange(spans, initial, interiorExpanded)
        assertEquals(1, innerEdit.size)
        assertTrue(innerEdit.single().bold)
        assertEquals(start, innerEdit.single().start)
        assertEquals(end + 2, innerEdit.single().end)
        assertEquals("بالعااالم", interiorExpanded.substring(innerEdit.single().start, innerEdit.single().end))

        // Delete a letter strictly INSIDE span: span contracts smoothly
        val interiorDeleted = "مرحبا بالعلم الجميل"
        val innerDel = InlineSpanEngine.adjustForTextChange(spans, initial, interiorDeleted)
        assertEquals(1, innerDel.size)
        assertTrue(innerDel.single().bold)
        assertEquals("بالعلم", interiorDeleted.substring(innerDel.single().start, innerDel.single().end))
    }

    @Test
    fun `inline table inserts strictly at cursor between paragraphs and preserves spans on both halves`() {
        val p1 = "الفقرة الأولى مهمة جداً"
        val p2 = "الفقرة الثانية فيها English text"
        val full = "$p1\n$p2"
        val p1BoldWord = "مهمة"
        val p2ItalicWord = "English"
        val initialSpans = listOf(
            InlineTextSpan(full.indexOf(p1BoldWord), full.indexOf(p1BoldWord) + p1BoldWord.length, bold = true),
            InlineTextSpan(full.indexOf(p2ItalicWord), full.indexOf(p2ItalicWord) + p2ItalicWord.length, italic = true)
        )

        var doc = NoteDocument(blocks = listOf(NoteBlock.TextBlock(id = "t1", text = full, spans = initialSpans)))

        // Place cursor directly after p1's newline
        val cursorOffset = p1.length
        val (withTable, table) = doc.insertTableAtCursor("t1", cursorOffset, rows = 2, cols = 2)
        doc = withTable

        // Verify exact block sequence: TextBlock(p1) -> TableBlock -> TextBlock(p2)
        assertEquals(3, doc.blocks.size)
        val leftBlock = doc.blocks[0] as NoteBlock.TextBlock
        val midTable = doc.blocks[1] as NoteBlock.TableBlock
        val rightBlock = doc.blocks[2] as NoteBlock.TextBlock

        assertEquals(p1, leftBlock.text)
        assertEquals(p2, rightBlock.text)
        assertEquals(table.id, midTable.id)
        assertEquals(2, midTable.rows.size)
        assertEquals(2, midTable.rows.first().size)

        // Bold span preserved on left paragraph; italic span preserved on right paragraph!
        val leftBold = leftBlock.spans.single()
        assertTrue(leftBold.bold)
        assertEquals(p1BoldWord, leftBlock.text.substring(leftBold.start, leftBold.end))

        val rightItalic = rightBlock.spans.single()
        assertTrue(rightItalic.italic)
        assertEquals(p2ItalicWord, rightBlock.text.substring(rightItalic.start, rightItalic.end))

        // Edit table cells, add/remove rows and columns
        doc = doc.updateTableCell(table.id, 0, 0, "البند")
            .updateTableCell(table.id, 0, 1, "القيمة")
            .updateTableCell(table.id, 1, 0, "الوقت")
            .updateTableCell(table.id, 1, 1, "صباحاً")
            .addTableRow(table.id)
            .addTableColumn(table.id)

        var editedTable = doc.blocks[1] as NoteBlock.TableBlock
        assertEquals(3, editedTable.rows.size)
        assertEquals(3, editedTable.rows.first().size)
        assertEquals("البند", editedTable.rows[0][0])
        assertEquals("صباحاً", editedTable.rows[1][1])

        doc = doc.removeTableRow(table.id).removeTableColumn(table.id)
        editedTable = doc.blocks[1] as NoteBlock.TableBlock
        assertEquals(2, editedTable.rows.size)
        assertEquals(2, editedTable.rows.first().size)

        // Insert a second table inside the trailing paragraph
        val (withSecondTable, table2) = doc.insertTableAtCursor(rightBlock.id, rightBlock.text.length, rows = 1, cols = 3)
        doc = withSecondTable
        assertEquals(2, doc.blocks.filterIsInstance<NoteBlock.TableBlock>().size)

        // Delete the first table and verify adjacent paragraphs merge cleanly preserving BOTH spans
        doc = doc.removeBlock(table.id)
        assertEquals(1, doc.blocks.filterIsInstance<NoteBlock.TableBlock>().size)
        val mergedFirst = doc.blocks.first() as NoteBlock.TextBlock
        assertEquals("$p1\n$p2", mergedFirst.text)
        assertTrue(mergedFirst.spans.any { it.bold && mergedFirst.text.substring(it.start, it.end) == p1BoldWord })
        assertTrue(mergedFirst.spans.any { it.italic && mergedFirst.text.substring(it.start, it.end) == p2ItalicWord })
        assertEquals(table2.id, doc.blocks[1].id)
    }

    @Test
    fun `Room persistence saves mixed document with zero duplicates on repeated autosaves`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.calendarDao()

            // First autosave inserts a brand-new note (id = 0) and returns row ID
            var doc = NoteDocument(blocks = listOf(NoteBlock.TextBlock(id = "t1", text = "أعلى الجدول\nأسفل الجدول")))
            doc = doc.applyFormatToggle("t1", 0, 4, InlineFormatToggle.BOLD)
            val (withTable, tbl) = doc.insertTableAtCursor("t1", "أعلى الجدول".length, 2, 2)
            doc = withTable.updateTableCell(tbl.id, 0, 0, "عمود 1")
                .updateTableCell(tbl.id, 1, 1, "نتيجة")
                .insertChecklistBlockAt(null)
                .let { d ->
                    val chk = d.blocks.filterIsInstance<NoteBlock.ChecklistBlock>().first()
                    d.copy(
                        blocks = d.blocks.map { b ->
                            if (b.id == chk.id) NoteBlock.ChecklistBlock(
                                id = chk.id,
                                items = listOf(
                                    NoteChecklistItem(checked = true, text = "مراجعة الفجر"),
                                    NoteChecklistItem(checked = false, text = "قراءة الورد")
                                )
                            ) else b
                        }
                    )
                }
                .upsertDrawingBlock(
                    strokes = listOf(
                        DrawingStroke("FF3C1810", 6f, listOf(DrawingPoint(0.1f, 0.2f), DrawingPoint(0.8f, 0.7f)))
                    )
                )

            val entity1 = NoteEntity(
                id = 0L,
                title = "",
                content = doc.toPlainTextProjection(),
                checklistJson = NoteSecurity.serializeChecklist(doc.primaryChecklistProjection()),
                richSpansJson = doc.toJson(),
                tableJson = "",
                drawingJson = doc.drawingJsonProjection()
            )
            val generatedId = dao.upsertNote(entity1)
            assertTrue(generatedId > 0L)

            // Subsequent autosave uses the returned ID -> MUST update same row, zero duplicates!
            val updatedDoc = doc.updateTableCell(tbl.id, 0, 1, "عمود 2")
            dao.upsertNote(
                entity1.copy(
                    id = generatedId,
                    content = updatedDoc.toPlainTextProjection(),
                    richSpansJson = updatedDoc.toJson()
                )
            )

            val allNotes = dao.observeNotes().first()
            assertEquals(1, allNotes.size)
            val saved = allNotes.single()
            assertEquals(generatedId, saved.id)
            assertTrue(saved.content.contains("عمود 2"))
            assertTrue(saved.content.contains("مراجعة الفجر"))

            val reopened = NoteDocument.fromNoteEntity(saved)
            assertEquals("أعلى الجدول", (reopened.blocks[0] as NoteBlock.TextBlock).text)
            assertTrue((reopened.blocks[0] as NoteBlock.TextBlock).spans.single().bold)
            val reopenedTable = reopened.blocks[1] as NoteBlock.TableBlock
            assertEquals("عمود 1", reopenedTable.rows[0][0])
            assertEquals("عمود 2", reopenedTable.rows[0][1])
            assertEquals("نتيجة", reopenedTable.rows[1][1])
            assertEquals("أسفل الجدول", (reopened.blocks[2] as NoteBlock.TextBlock).text)
            val reopenedChk = reopened.blocks.filterIsInstance<NoteBlock.ChecklistBlock>().single()
            assertEquals(2, reopenedChk.items.size)
            assertTrue(reopenedChk.items[0].checked)
            assertFalse(reopenedChk.items[1].checked)
            val reopenedDrw = reopened.blocks.filterIsInstance<NoteBlock.DrawingBlock>().single()
            assertEquals(2, reopenedDrw.strokes.single().points.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `legacy v1 NoteEntity migrates losslessly with formatting table and drawing`() {
        val legacyMeta = NoteRichMetadata(isBold = true, fontKey = "AMIRI", fontSizeSp = 19f)
        val strokesJson = NoteDocument.serializeStrokes(
            listOf(DrawingStroke("FF1E56A0", 4f, listOf(DrawingPoint(0f, 0f), DrawingPoint(1f, 1f))))
        )
        val legacy = NoteEntity(
            id = 42L,
            title = "ملاحظة قديمة",
            content = "نص قديم من الإصدار السابق",
            noteType = "TEXT",
            richSpansJson = legacyMeta.toJson(),
            tableJson = "أ|ب\n1|2",
            drawingJson = strokesJson
        )

        val migrated = NoteDocument.fromNoteEntity(legacy)
        assertEquals("AMIRI", migrated.fontKey)
        assertEquals(19f, migrated.fontSizeSp, 0.01f)
        val textBlock = migrated.blocks.filterIsInstance<NoteBlock.TextBlock>().first()
        assertEquals("نص قديم من الإصدار السابق", textBlock.text)
        assertTrue(textBlock.spans.single().bold)
        val tableBlock = migrated.blocks.filterIsInstance<NoteBlock.TableBlock>().single()
        assertEquals(listOf(listOf("أ", "ب"), listOf("1", "2")), tableBlock.rows)
        val drawingBlock = migrated.blocks.filterIsInstance<NoteBlock.DrawingBlock>().single()
        assertEquals(1, drawingBlock.strokes.size)

        // Legacy checklist note migrates cleanly too
        val legacyChecklist = NoteEntity(
            id = 43L,
            title = "قائمة قديمة",
            content = "",
            noteType = "CHECKLIST",
            checklistJson = "1|أنجزت المهمة\n0|مهمة قادمة"
        )
        val migratedChk = NoteDocument.fromNoteEntity(legacyChecklist)
        val chkBlock = migratedChk.blocks.filterIsInstance<NoteBlock.ChecklistBlock>().single()
        assertEquals(2, chkBlock.items.size)
        assertTrue(chkBlock.items[0].checked)
        assertEquals("أنجزت المهمة", chkBlock.items[0].text)
        assertFalse(chkBlock.items[1].checked)
        assertEquals("مهمة قادمة", chkBlock.items[1].text)
    }

    @Test
    fun `NoteSecurity encrypts and clears drawingJson and richSpansJson while locked`() {
        val doc = NoteDocument(
            blocks = listOf(
                NoteBlock.TextBlock(id = "t1", text = "سر خاص", spans = listOf(InlineTextSpan(0, 2, bold = true))),
                NoteBlock.DrawingBlock(
                    id = "d1",
                    strokes = listOf(DrawingStroke("FF3C1810", 5f, listOf(DrawingPoint(0.2f, 0.3f), DrawingPoint(0.6f, 0.9f))))
                )
            )
        )
        val plain = NoteEntity(
            id = 10L,
            title = "عنوان سري",
            content = doc.toPlainTextProjection(),
            richSpansJson = doc.toJson(),
            drawingJson = doc.drawingJsonProjection()
        )

        val locked = NoteSecurity.lockNote(plain, "998877", visibilityMode = "ANONYMOUS")
        assertTrue(locked.isLocked)
        assertEquals("", locked.title)
        assertEquals("", locked.content)
        assertEquals("", locked.richSpansJson)
        assertEquals("", locked.drawingJson)
        assertNotNull(locked.lockedCipherText)

        // Wrong secret fails
        assertNull(NoteSecurity.unlockNote(locked, "wrong"))

        // Correct secret restores full rich document AND drawing strokes identically
        val unlocked = NoteSecurity.unlockNote(locked, "998877")
        assertNotNull(unlocked)
        val restoredDoc = NoteDocument.fromNoteEntity(unlocked!!)
        assertEquals("سر خاص", (restoredDoc.blocks[0] as NoteBlock.TextBlock).text)
        assertTrue((restoredDoc.blocks[0] as NoteBlock.TextBlock).spans.single().bold)
        assertEquals(2, (restoredDoc.blocks[1] as NoteBlock.DrawingBlock).strokes.single().points.size)
        assertEquals(plain.drawingJson, unlocked.drawingJson)
    }

    @Test
    fun `long document with 500 lines and 5 inline tables serializes and parses cleanly`() {
        val blocks = mutableListOf<NoteBlock>()
        repeat(5) { idx ->
            val paragraph = (1..100).joinToString("\n") { line -> "فقرة $idx سطر $line مع كلمة مهمة" }
            blocks.add(
                NoteBlock.TextBlock(
                    id = "p_$idx",
                    text = paragraph,
                    spans = listOf(InlineTextSpan(0, 8, bold = true))
                )
            )
            blocks.add(
                NoteBlock.TableBlock(
                    id = "tbl_$idx",
                    rows = listOf(listOf("حقل $idx", "قيمة $idx"), listOf("تاريخ", "2026"))
                )
            )
        }
        val doc = NoteDocument(blocks = blocks)
        val t0 = System.nanoTime()
        val json = doc.toJson()
        val parsed = NoteDocument.fromNoteEntity(NoteEntity(title = "", content = "", richSpansJson = json))
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        assertEquals(10, parsed.blocks.size)
        assertEquals(5, parsed.blocks.filterIsInstance<NoteBlock.TableBlock>().size)
        assertTrue("Expected long doc round-trip < 1500ms, took ${elapsedMs}ms", elapsedMs < 1_500L)
    }
}
