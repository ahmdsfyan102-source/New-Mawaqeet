package com.example.domain.calendar

/**
 * Built-in calculated religious occasions honoring the persistent Hijri offset (-1 / 0 / +1).
 * Derived purely mathematically from HijriCalendar — zero fabricated rulings or external network calls.
 */
data class ReligiousOccasionItem(
    val titleAr: String,
    val categoryKey: String, // MONTH_START | SEASON | EID | SPECIAL_DAYS
    val hijriDay: Int,
    val hijriMonth: Int,
    val hijriYear: Int
)

object ReligiousOccasions {
    fun forDay(epochMillis: Long, timeZoneId: String, hijriOffset: Int): List<ReligiousOccasionItem> {
        val h = HijriCalendar.fromEpochMillis(epochMillis, timeZoneId, hijriOffset)
        val out = mutableListOf<ReligiousOccasionItem>()

        // Beginning of every Hijri month
        if (h.day == 1) {
            if (h.month == 1) {
                out.add(ReligiousOccasionItem("رأس السنة الهجرية", "EID", h.day, h.month, h.year))
            } else {
                out.add(ReligiousOccasionItem("بداية شهر ${h.monthNameAr}", "MONTH_START", h.day, h.month, h.year))
            }
        }
        // Key Islamic calendar months & seasonal markers
        when (h.month) {
            1 -> {
                if (h.day == 9) out.add(ReligiousOccasionItem("تاسوعاء", "SPECIAL_DAYS", h.day, h.month, h.year))
                if (h.day == 10) out.add(ReligiousOccasionItem("يوم عاشوراء", "SPECIAL_DAYS", h.day, h.month, h.year))
            }
            7 -> if (h.day == 1) out.add(ReligiousOccasionItem("غرة شهر رجب", "SEASON", h.day, h.month, h.year))
            8 -> if (h.day == 1) out.add(ReligiousOccasionItem("غرة شهر شعبان", "SEASON", h.day, h.month, h.year))
            9 -> {
                if (h.day == 1) out.add(ReligiousOccasionItem("بداية شهر رمضان المبارك", "SEASON", h.day, h.month, h.year))
                if (h.day in 21..30) out.add(ReligiousOccasionItem("العشر الأواخر من رمضان", "SEASON", h.day, h.month, h.year))
            }
            10 -> if (h.day == 1) out.add(ReligiousOccasionItem("عيد الفطر المبارك", "EID", h.day, h.month, h.year))
            12 -> {
                if (h.day in 1..8) out.add(ReligiousOccasionItem("عشر ذي الحجة", "SEASON", h.day, h.month, h.year))
                if (h.day == 9) out.add(ReligiousOccasionItem("يوم عرفة", "SPECIAL_DAYS", h.day, h.month, h.year))
                if (h.day == 10) out.add(ReligiousOccasionItem("عيد الأضحى المبارك", "EID", h.day, h.month, h.year))
                if (h.day in 11..13) out.add(ReligiousOccasionItem("أيام التشريق", "SPECIAL_DAYS", h.day, h.month, h.year))
            }
        }
        return out
    }
}
