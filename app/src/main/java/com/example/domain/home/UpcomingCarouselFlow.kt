package com.example.domain.home

import com.example.data.local.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private data class CarouselQuery(
    val enabled: Boolean,
    val categories: Set<CarouselCategory>,
    val timeZoneId: String,
    val maxItems: Int
)

private fun <T> Flow<List<T>>.whenEnabled(enabled: Boolean): Flow<List<T>> =
    if (enabled) this else flowOf(emptyList())

/**
 * Only subscribe to enabled categories, and only rebuild the query when carousel
 * settings actually change. Disabling the carousel releases all its data sources.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun observeUpcomingCarousel(
    settings: Flow<AppSettingsEntity>,
    nowMillis: Flow<Long>,
    tasks: Flow<List<TaskEntity>>,
    events: Flow<List<CalendarEventEntity>>,
    occasions: Flow<List<OccasionEntity>>,
    medications: Flow<List<MedicationEntity>>,
    studyItems: Flow<List<StudyItemEntity>>,
    trips: Flow<List<TripEntity>>
): Flow<List<UpcomingCarouselItem>> = settings.map {
    CarouselQuery(
        enabled = it.homeCarouselEnabled,
        categories = CarouselCategory.parseEnabled(it.homeCarouselCategoriesCsv),
        timeZoneId = it.timeZoneId,
        maxItems = it.homeCarouselMaxItems
    )
}.distinctUntilChanged().flatMapLatest { query ->
    if (!query.enabled || query.categories.isEmpty() || query.maxItems <= 0) {
        flowOf(emptyList<UpcomingCarouselItem>())
    } else {
        val planning = combine(
            tasks.whenEnabled(CarouselCategory.TASK in query.categories),
            events.whenEnabled(CarouselCategory.APPOINTMENT in query.categories),
            occasions.whenEnabled(CarouselCategory.OCCASION in query.categories)
        ) { t, e, o -> Triple(t, e, o) }

        val personal = combine(
            medications.whenEnabled(CarouselCategory.MEDICATION in query.categories),
            studyItems.whenEnabled(CarouselCategory.STUDY in query.categories),
            trips.whenEnabled(CarouselCategory.TRAVEL in query.categories)
        ) { m, s, t -> Triple(m, s, t) }

        combine(nowMillis, planning, personal) { now, plan, person ->
            UpcomingCarouselBuilder.build(
                nowMillis = now,
                timeZoneId = query.timeZoneId,
                enabledCategoriesCsv = CarouselCategory.toCsv(query.categories),
                maxItems = query.maxItems,
                tasks = plan.first,
                events = plan.second,
                occasions = plan.third,
                medications = person.first,
                studyItems = person.second,
                trips = person.third
            )
        }
    }
}
