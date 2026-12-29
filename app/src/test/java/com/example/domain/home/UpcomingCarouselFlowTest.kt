package com.example.domain.home

import com.example.data.local.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UpcomingCarouselFlowTest {
    @Test
    fun disabledAndUnselectedCategoriesAreNotCollected() = runTest {
        val settings = MutableStateFlow(AppSettingsEntity(homeCarouselEnabled = false))
        val now = MutableStateFlow(1_750_000_000_000L)
        val tasks = MutableStateFlow<List<TaskEntity>>(emptyList())
        val events = MutableStateFlow<List<CalendarEventEntity>>(emptyList())
        val occasions = MutableStateFlow<List<OccasionEntity>>(emptyList())
        val meds = MutableStateFlow<List<MedicationEntity>>(emptyList())
        val study = MutableStateFlow<List<StudyItemEntity>>(emptyList())
        val trips = MutableStateFlow<List<TripEntity>>(emptyList())
        var taskStarts = 0
        val results = mutableListOf<List<UpcomingCarouselItem>>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            observeUpcomingCarousel(
                settings, now, tasks.onStart { taskStarts++ }, events, occasions, meds, study, trips
            ).collect { results.add(it) }
        }
        runCurrent()
        assertEquals(emptyList<UpcomingCarouselItem>(), results.last())
        assertEquals(0, now.subscriptionCount.value)
        assertEquals(0, tasks.subscriptionCount.value)
        assertEquals(0, events.subscriptionCount.value)

        settings.value = settings.value.copy(homeCarouselEnabled = true, homeCarouselCategoriesCsv = "TASK")
        runCurrent()
        assertEquals(1, tasks.subscriptionCount.value)
        assertEquals(1, now.subscriptionCount.value)
        assertEquals(1, taskStarts)
        listOf(events, occasions, meds, study, trips).forEach {
            assertEquals(0, it.subscriptionCount.value)
        }

        tasks.value = listOf(TaskEntity(id = 42L, title = "Upcoming", dueEpochMillis = now.value + 60_000))
        runCurrent()
        assertEquals("TASK_42", results.last().single().uniqueId)

        // An unrelated setting update must not restart the subscriptions.
        settings.value = settings.value.copy(salawatDailyCount = 1)
        runCurrent()
        assertEquals(1, taskStarts)
        assertEquals("TASK_42", results.last().single().uniqueId)

        settings.value = settings.value.copy(homeCarouselCategoriesCsv = "APPOINTMENT")
        runCurrent()
        assertEquals(0, tasks.subscriptionCount.value)
        assertEquals(1, events.subscriptionCount.value)
        assertEquals(emptyList<UpcomingCarouselItem>(), results.last())

        settings.value = settings.value.copy(homeCarouselEnabled = false)
        runCurrent()
        assertEquals(0, events.subscriptionCount.value)
        assertEquals(0, now.subscriptionCount.value)
        collector.cancel()
    }
}
