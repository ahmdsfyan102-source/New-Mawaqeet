package com.example.domain.home

import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.ui.theme.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime
import java.time.ZoneId

class AppearanceAndCarouselTest {

    @Test
    fun `CornerTokens clamps base radius and derives proportional hierarchy`() {
        val zero = CornerTokens.fromBase(-5f)
        assertEquals(0f, zero.baseDp, 0.001f)
        assertEquals(0.dp, zero.card)
        assertEquals(0.dp, zero.small)

        val def = CornerTokens.fromBase(18f)
        assertEquals(18.dp, def.card)
        assertTrue(def.small < def.medium && def.medium < def.card && def.card < def.hero && def.hero <= def.pill)

        val max = CornerTokens.fromBase(64f)
        assertEquals(32f, max.baseDp, 0.001f)
        assertEquals(32.dp, max.card)
    }

    @Test
    fun `AppBackgroundPresets parses valid 6 and 8 digit hex and rejects invalid`() {
        assertNotNull(AppBackgroundPresets.parseHexOrNull("EEE7DC"))
        assertNotNull(AppBackgroundPresets.parseHexOrNull("#FF1D1613"))
        assertNull(AppBackgroundPresets.parseHexOrNull(""))
        assertNull(AppBackgroundPresets.parseHexOrNull("#12345"))
        assertNull(AppBackgroundPresets.parseHexOrNull("ZZZZZZ"))
    }

    @Test
    fun `dark mode surface and text contrast meet WCAG AA thresholds`() {
        val primaryRatio = ContrastUtils.contrastRatio(NightTextPrimary, NightCard)
        val secondaryRatio = ContrastUtils.contrastRatio(NightTextSecondary, NightCard)
        val mutedRatio = ContrastUtils.contrastRatio(NightTextMuted, NightCard)
        val goldRatio = ContrastUtils.contrastRatio(NightGoldText, NightCard)
        val elevatedRatio = ContrastUtils.contrastRatio(NightTextPrimary, NightCardElevated)

        assertTrue("Expected NightTextPrimary on NightCard >= 4.5, was $primaryRatio", primaryRatio >= 4.5)
        assertTrue("Expected NightTextSecondary on NightCard >= 4.5, was $secondaryRatio", secondaryRatio >= 4.5)
        assertTrue("Expected NightTextMuted on NightCard >= 4.5, was $mutedRatio", mutedRatio >= 4.5)
        assertTrue("Expected NightGoldText on NightCard >= 4.5, was $goldRatio", goldRatio >= 4.5)
        assertTrue("Expected NightTextPrimary on NightCardElevated >= 4.5, was $elevatedRatio", elevatedRatio >= 4.5)
    }

    @Test
    fun `ForgottenDhikrCard enforces exact 5 dhikr sequence with 10 taps each and auto advance`() {
        assertEquals("واذكر ربك إذا نسيت", ForgottenDhikrCard.CARD_TITLE_AR)
        assertEquals(
            listOf(
                "سبحان الله",
                "الحمد لله",
                "لا إله إلا الله",
                "الله أكبر",
                "لا حول ولا قوة إلا بالله"
            ),
            ForgottenDhikrCard.SEQUENCE
        )
        assertEquals("أحسنت، لقد أتممت الأذكار.", ForgottenDhikrCard.COMPLETION_MESSAGE_AR)

        var state = ForgottenDhikrCard.reset()
        assertEquals(0, state.stepIndex)
        assertEquals(0, state.stepCount)
        assertFalse(state.completed)

        for (step in 0 until 5) {
            assertEquals(ForgottenDhikrCard.SEQUENCE[step], state.currentDhikr)
            repeat(9) { tap ->
                state = ForgottenDhikrCard.advance(state)
                assertEquals(step, state.stepIndex)
                assertEquals(tap + 1, state.stepCount)
                assertFalse(state.completed)
            }
            // 10th tap advances to next dhikr and resets step count to 0 (or completes on 5th)
            state = ForgottenDhikrCard.advance(state)
            assertEquals(0, state.stepCount)
            if (step < 4) {
                assertEquals(step + 1, state.stepIndex)
                assertFalse(state.completed)
            } else {
                assertTrue(state.completed)
            }
        }

        // Extra taps after completion stay completed at count 0
        val extra = ForgottenDhikrCard.advance(state)
        assertTrue(extra.completed)
        assertEquals(0, extra.stepCount)

        // Reset clears back to first dhikr
        val reset = ForgottenDhikrCard.reset()
        assertEquals(0, reset.stepIndex)
        assertEquals(0, reset.stepCount)
        assertFalse(reset.completed)
    }

    @Test
    fun `UpcomingCarouselBuilder returns real items sorted chronologically and filters disabled categories`() {
        val zone = ZoneId.of("Asia/Riyadh")
        val now = ZonedDateTime.of(2026, 5, 10, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val tasks = listOf(
            TaskEntity(id = 1, title = "مهمة بعد ساعتين", dueEpochMillis = now + 2 * 3_600_000L),
            TaskEntity(id = 2, title = "مهمة منجزة", isCompleted = true, dueEpochMillis = now + 1_800_000L)
        )
        val events = listOf(
            CalendarEventEntity(
                id = 10,
                title = "اجتماع",
                startEpochMillis = now + 3_600_000L,
                endEpochMillis = now + 5_400_000L
            )
        )
        val trips = listOf(
            TripEntity(
                id = 20,
                title = "رحلة الرياض",
                origin = "جدة",
                destination = "الرياض",
                startEpochMillis = now + 5 * 3_600_000L,
                endEpochMillis = now + 10 * 3_600_000L
            )
        )
        val study = listOf(
            StudyItemEntity(
                id = 30,
                itemType = "EXAM",
                title = "اختبار فقه",
                startEpochMillis = now + 30 * 60_000L,
                endEpochMillis = now + 90 * 60_000L
            )
        )
        val meds = listOf(
            MedicationEntity(
                id = 40,
                name = "فيتامين د",
                doseText = "حبة واحدة",
                startDateIso = "2026-05-01",
                exactTimesCsv = "10:15,22:00"
            )
        )
        val occasions = listOf(
            OccasionEntity(id = 50, name = "زيارة عائلية", category = "عائلية", dateIso = "2026-05-11", timeText = "19:00")
        )

        val all = UpcomingCarouselBuilder.build(
            nowMillis = now,
            timeZoneId = "Asia/Riyadh",
            enabledCategoriesCsv = CarouselCategory.defaultCsv,
            maxItems = 10,
            tasks = tasks,
            events = events,
            occasions = occasions,
            medications = meds,
            studyItems = study,
            trips = trips
        )
        // Completed task must be excluded -> 6 real upcoming items
        assertEquals(6, all.size)
        // Strictly chronological order
        assertEquals(listOf("فيتامين د", "اختبار فقه", "اجتماع", "مهمة بعد ساعتين", "رحلة الرياض", "زيارة عائلية"), all.map { it.title })

        // Filter to only TASK + STUDY
        val filtered = UpcomingCarouselBuilder.build(
            nowMillis = now,
            timeZoneId = "Asia/Riyadh",
            enabledCategoriesCsv = "TASK,STUDY",
            maxItems = 10,
            tasks = tasks,
            events = events,
            occasions = occasions,
            medications = meds,
            studyItems = study,
            trips = trips
        )
        assertEquals(listOf("اختبار فقه", "مهمة بعد ساعتين"), filtered.map { it.title })

        // Empty sources produce empty list (no fabricated entries)
        val empty = UpcomingCarouselBuilder.build(
            nowMillis = now,
            timeZoneId = "Asia/Riyadh",
            enabledCategoriesCsv = CarouselCategory.defaultCsv,
            maxItems = 6,
            tasks = emptyList(),
            events = emptyList(),
            occasions = emptyList(),
            medications = emptyList(),
            studyItems = emptyList(),
            trips = emptyList()
        )
        assertTrue(empty.isEmpty())
    }
}
