package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.components.ResponsiveWeekdaySelector
import com.example.ui.theme.MawaqeetTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies that all 7 weekdays remain visible and interactive inside narrow Arabic RTL
 * dialogs even at enlarged font scales (1.5f).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeekdaySelectorComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun allSevenWeekdaysVisibleAndTappableInNarrowRtlDialogAtLargeFontScale() {
        var selectedDaysResult: Set<Int> = emptySet()

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.5f)
            ) {
                MawaqeetTheme {
                    val selectedState = remember { mutableStateOf(emptySet<Int>()) }
                    Box(modifier = Modifier.width(244.dp)) {
                        ResponsiveWeekdaySelector(
                            selectedDays = selectedState.value,
                            onToggleDay = { dow ->
                                val next = if (dow in selectedState.value) {
                                    selectedState.value - dow
                                } else {
                                    selectedState.value + dow
                                }
                                selectedState.value = next
                                selectedDaysResult = next
                            },
                            testTagPrefix = "recurrence_day"
                        )
                    }
                }
            }
        }

        // All 7 ISO weekdays (1=Mon .. 7=Sun) must be displayed without clipping/dropping
        for (dow in 1..7) {
            composeRule.onNodeWithTag("recurrence_day_$dow").assertIsDisplayed()
        }

        // Friday (5) must be tappable and toggle on
        composeRule.onNodeWithTag("recurrence_day_5").performClick()
        composeRule.waitForIdle()
        assertTrue("Expected Friday (ISO 5) to be selected after tapping", 5 in selectedDaysResult)
    }
}
