package com.example

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import android.util.SizeF
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppSettingsEntity
import com.example.data.local.PrayerConfigEntity
import com.example.data.local.PrayerNotificationEntity
import com.example.data.local.SakinahActiveSessionEntity
import com.example.platform.InteractiveWindowDescriptor
import com.example.platform.ReminderScheduler
import com.example.platform.SakinahUsageMonitor
import com.example.platform.WidgetSurfaceRenderer
import com.example.ui.screens.notes.InlineSpanEngine
import com.example.ui.screens.notes.InlineTextSpan
import com.example.ui.screens.notes.NoteBlock
import com.example.ui.screens.notes.NoteChecklistItem
import com.example.ui.screens.notes.NoteDocument
import com.example.ui.screens.notes.NoteFontCatalog
import com.example.ui.screens.notes.NoteToolbarGroup
import com.example.ui.screens.notes.NoteToolbarItem
import com.example.ui.screens.notes.NoteToolbarPreferences
import com.example.ui.screens.tasbeeh.RealisticBeadGestureTracker
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.EspressoBrown
import com.example.ui.theme.NightBackground
import com.example.ui.theme.NightCard
import com.example.ui.theme.NightCardElevated
import com.example.ui.theme.NightGoldText
import com.example.ui.theme.NightOutline
import com.example.ui.theme.NightSurface
import com.example.ui.theme.NightTextMuted
import com.example.ui.theme.NightTextPrimary
import com.example.ui.theme.NightTextSecondary
import com.example.ui.theme.WarmIvory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FunctionalFixesRegressionTest {

    @After
    fun tearDown() {
        SakinahUsageMonitor.clearAuthorizedLaunchTransition()
    }

    @Test
    fun sakinah_authorizedLaunchTransition_preventsFalseSplitScreenBypass_andEnforcesRealViolations() {
        val mawaqeetPkg = "com.mawaqeet.app"
        val now = System.currentTimeMillis()
        val session = SakinahActiveSessionEntity(
            id = 42L,
            title = "تركيز",
            mode = "STRICT",
            restrictionScope = SakinahUsageMonitor.SCOPE_FULL_PHONE,
            allowedPackagesCsv = "com.whatsapp,com.telegram.messenger",
            activeAuthorizedPackage = "com.whatsapp",
            startEpochMillis = now - 60_000L,
            endEpochMillis = now + 600_000L
        )
        val allowed = setOf("com.whatsapp", "com.telegram.messenger")

        SakinahUsageMonitor.recordAuthorizedLaunch(session.id, "com.whatsapp", nowMs = now)
        assertTrue(SakinahUsageMonitor.isWithinAuthorizedLaunchTransition(session.id, "com.whatsapp", nowMs = now + 500L))
        assertFalse(SakinahUsageMonitor.isWithinAuthorizedLaunchTransition(session.id, "com.whatsapp", nowMs = now + 5_000L))

        val handoffWindows = listOf(
            InteractiveWindowDescriptor(1, mawaqeetPkg, isFocused = false, windowType = 1),
            InteractiveWindowDescriptor(2, "com.whatsapp", isFocused = true, windowType = 1)
        )
        assertNull(
            SakinahUsageMonitor.evaluateSingleVisibleAppPolicy(
                handoffWindows, mawaqeetPkg, session, allowed, "msg", isLaunchTransition = true
            )
        )

        val splitViolation = SakinahUsageMonitor.evaluateSingleVisibleAppPolicy(
            handoffWindows, mawaqeetPkg, session, allowed, "msg", isLaunchTransition = false
        )
        assertNotNull(splitViolation)
        assertEquals("SPLIT_SCREEN_BYPASS", splitViolation!!.reasonType)

        val dualThirdParty = listOf(
            InteractiveWindowDescriptor(1, "com.whatsapp", isFocused = true, windowType = 1),
            InteractiveWindowDescriptor(2, "com.telegram.messenger", isFocused = false, windowType = 1)
        )
        val dualDecision = SakinahUsageMonitor.evaluateSingleVisibleAppPolicy(
            dualThirdParty, mawaqeetPkg, session, allowed, "msg", isLaunchTransition = true
        )
        assertNotNull(dualDecision)
        assertEquals("MULTI_WINDOW_BLOCK", dualDecision!!.reasonType)

        val unauthorizedSwitch = listOf(
            InteractiveWindowDescriptor(1, "com.telegram.messenger", isFocused = true, windowType = 1)
        )
        val switchDecision = SakinahUsageMonitor.evaluateSingleVisibleAppPolicy(
            unauthorizedSwitch, mawaqeetPkg, session, allowed, "msg", isLaunchTransition = false
        )
        assertNotNull(switchDecision)
        assertEquals("REQUIRES_AUTHORIZATION", switchDecision!!.reasonType)

        SakinahUsageMonitor.clearAuthorizedLaunchTransition()
        assertFalse(SakinahUsageMonitor.isWithinAuthorizedLaunchTransition(session.id, "com.whatsapp", nowMs = now + 100L))
    }

    @Test
    fun reminderScheduler_globalDisabled_returnsEmptySet() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scheduler = ReminderScheduler(context)
        val settings = AppSettingsEntity(
            globalNotifsEnabled = false,
            locationSelected = true,
            latitude = 21.4225,
            longitude = 39.8262,
            timeZoneId = "Asia/Riyadh"
        )
        val configs = listOf(PrayerConfigEntity(prayerKey = "FAJR", adhanEnabled = true))
        val custom = listOf(
            PrayerNotificationEntity(
                id = 7L,
                prayerKey = "FAJR",
                label = "قبل الفجر",
                triggerType = "BEFORE",
                offsetMinutes = 10,
                alertMode = "STANDARD",
                isEnabled = true
            )
        )
        val activeCodes = scheduler.schedulePrayerReminders(settings, configs, custom)
        assertTrue(activeCodes.isEmpty())
    }

    @Test
    fun widgetSurfaceRenderer_preservesAspectRatio_respectsIpcClamps_andResolvesOptions() {
        val sizes = arrayListOf(SizeF(160f, 220f), SizeF(320f, 120f))
        val options = Bundle().apply {
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, sizes)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 320)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 120)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 220)
        }

        val portrait = WidgetSurfaceRenderer.resolveDimensionsDp(options, 220, 140, isLandscape = false)
        val landscape = WidgetSurfaceRenderer.resolveDimensionsDp(options, 220, 140, isLandscape = true)
        assertEquals("portrait width", 160f, portrait.widthDp, 0.1f)
        assertEquals("portrait height", 220f, portrait.heightDp, 0.1f)
        assertEquals("landscape width", 320f, landscape.widthDp, 0.1f)
        assertEquals("landscape height", 120f, landscape.heightDp, 0.1f)

        val (bmpW, bmpH) = WidgetSurfaceRenderer.computeSurfaceBitmapSize(600f, 300f, density = 3.5f)
        assertTrue("sides <= 1200, got ${bmpW}x${bmpH}", bmpW <= 1200 && bmpH <= 1200)
        assertTrue("area <= 520_000, got ${bmpW.toLong() * bmpH.toLong()}", bmpW.toLong() * bmpH.toLong() <= 520_000L)
        val expectedRatio = 600f / 300f
        val actualRatio = bmpW.toFloat() / bmpH.toFloat()
        assertTrue("Expected aspect ratio $expectedRatio, got $actualRatio", abs(expectedRatio - actualRatio) < 0.05f)

        val bmp = WidgetSurfaceRenderer.drawRoundedBackground(
            widthDp = 300f,
            heightDp = 150f,
            density = 2.0f,
            cornerRadiusDp = 22f,
            fillColor = 0xFF2C221D.toInt(),
            borderColor = 0xFF8C7567.toInt()
        )
        assertNotNull(bmp)
        assertTrue("bmp ratio ${bmp.width}x${bmp.height}", abs((bmp.width.toFloat() / bmp.height.toFloat()) - 2.0f) < 0.05f)
        bmp.recycle()
    }

    @Test
    fun nightModePalette_meetsWcagContrast_andDayColorsPreserved() {
        val surfaces = listOf(NightBackground, NightSurface, NightCard, NightCardElevated)
        val texts = listOf(NightTextPrimary, NightTextSecondary, NightTextMuted, NightGoldText)
        surfaces.forEach { bg ->
            texts.forEach { fg ->
                val ratio = ContrastUtils.contrastRatio(fg, bg)
                assertTrue("Expected >= 4.5:1 for $fg on $bg, got $ratio", ratio >= 4.5)
            }
        }
        listOf(NightBackground, NightCard, NightCardElevated).forEach { bg ->
            val outlineRatio = ContrastUtils.contrastRatio(NightOutline, bg)
            assertTrue("Expected outline >= 3.0:1 on $bg, got $outlineRatio", outlineRatio >= 3.0)
        }
        assertEquals(0xFFEEE7DC.toInt(), android.graphics.Color.rgb(
            (WarmIvory.red * 255).toInt(), (WarmIvory.green * 255).toInt(), (WarmIvory.blue * 255).toInt()
        ))
        assertEquals(0xFF3C1810.toInt(), android.graphics.Color.rgb(
            (EspressoBrown.red * 255).toInt(), (EspressoBrown.green * 255).toInt(), (EspressoBrown.blue * 255).toInt()
        ))
    }

    @Test
    fun realisticBeadGestureTracker_countsOncePerDrag_guardsCooldown_andIgnoresTapAfterDrag() {
        val tracker = RealisticBeadGestureTracker(thresholdPx = 50f, minCountIntervalMs = 75L)
        tracker.onDragStart()
        assertEquals(0, tracker.onDrag(25f, nowMs = 1_000L))
        assertEquals(1, tracker.onDrag(35f, nowMs = 1_010L))
        assertEquals(0, tracker.onDrag(80f, nowMs = 1_100L))
        assertTrue(tracker.onDragEnd(nowMs = 1_120L))

        assertFalse(tracker.onTap(nowMs = 1_180L))
        assertTrue(tracker.onTap(nowMs = 1_400L))
        assertFalse(tracker.onTap(nowMs = 1_430L))

        tracker.onDragStart()
        assertEquals(-1, tracker.onDrag(-60f, nowMs = 1_600L))
        assertTrue(tracker.onDragEnd(nowMs = 1_620L))
    }

    @Test
    fun noteToolbarPreferences_roundTrip_move_toggle_andResilience() {
        val defaults = NoteToolbarPreferences.defaultConfig(NoteToolbarGroup.FORMAT)
        val toggled = NoteToolbarPreferences.toggleEnabled(defaults, NoteToolbarItem.ITALIC)
        assertEquals(defaults.map { it.item }, toggled.map { it.item })
        assertFalse(toggled.first { it.item == NoteToolbarItem.ITALIC }.enabled)

        val moved = NoteToolbarPreferences.moveItem(toggled, fromIndex = 0, toIndex = 2)
        assertEquals(NoteToolbarItem.BOLD, moved[2].item)
        assertFalse(moved.first { it.item == NoteToolbarItem.ITALIC }.enabled)

        val encoded = NoteToolbarPreferences.encode(moved)
        val decoded = NoteToolbarPreferences.decode(encoded, NoteToolbarGroup.FORMAT)
        assertEquals(moved, decoded)

        val partial = NoteToolbarPreferences.decode("UNKNOWN:1,HIGHLIGHT:0,BOLD:1", NoteToolbarGroup.FORMAT)
        assertEquals(NoteToolbarItem.HIGHLIGHT, partial[0].item)
        assertFalse(partial[0].enabled)
        assertEquals(NoteToolbarItem.BOLD, partial[1].item)
        assertTrue(partial[1].enabled)
        assertEquals(defaults.size, partial.size)
    }

    @Test
    fun noteDocument_normalizeToGlobalFont_stripsOverrides_mapsWeights_andPreservesFormatting() {
        val sampleText = "بسم الله الرحمن الرحيم"
        val span = InlineTextSpan(
            start = 0,
            end = sampleText.length,
            bold = true,
            italic = true,
            underline = true,
            colorHex = "#286B50",
            highlightHex = "#FFF59D",
            fontKey = "CAIRO",
            fontWeightValue = 800
        )
        val doc = NoteDocument(
            fontKey = "CAIRO",
            blocks = listOf(
                NoteBlock.TextBlock(id = "t1", text = sampleText, spans = listOf(span)),
                NoteBlock.ChecklistBlock(id = "c1", items = listOf(NoteChecklistItem(text = "مهمة", checked = true))),
                NoteBlock.TableBlock(id = "tb1", rows = listOf(listOf("أ", "ب"))),
                NoteBlock.DrawingBlock(id = "d1", strokes = emptyList())
            )
        )

        val targetGlobalFont = "THMANYAH"
        val normalized = doc.normalizeToGlobalFont(targetGlobalFont)
        assertEquals(targetGlobalFont, normalized.fontKey)
        assertEquals(4, normalized.blocks.size)

        val normTextBlock = normalized.blocks[0] as NoteBlock.TextBlock
        assertEquals(sampleText, normTextBlock.text)
        val normSpan = normTextBlock.spans.single()
        assertEquals("", normSpan.fontKey)
        assertEquals(NoteFontCatalog.nearestSupportedWeight(targetGlobalFont, 800), normSpan.fontWeightValue)
        assertTrue(normSpan.bold)
        assertTrue(normSpan.italic)
        assertTrue(normSpan.underline)
        assertEquals("#286B50", normSpan.colorHex)
        assertEquals("#FFF59D", normSpan.highlightHex)

        val annotated = InlineSpanEngine.toAnnotatedString(
            text = normTextBlock.text,
            spans = normTextBlock.spans,
            activeGlobalFontKey = targetGlobalFont
        )
        assertEquals(sampleText, annotated.text)
        val style = annotated.spanStyles.first().item
        assertNull(style.fontFamily)
        assertEquals(FontWeight(NoteFontCatalog.nearestSupportedWeight(targetGlobalFont, 800)), style.fontWeight)
        assertEquals(FontStyle.Italic, style.fontStyle)
        assertEquals(TextDecoration.Underline, style.textDecoration)
    }
}
