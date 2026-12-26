package com.example.domain.prayer

import com.example.data.local.PrayerConfigEntity
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.*

enum class PrayerKey(val labelAr: String, val isSunrise: Boolean = false) {
    FAJR("الفجر"),
    SUNRISE("الشروق", isSunrise = true),
    DHUHR("الظهر"),
    ASR("العصر"),
    MAGHRIB("المغرب"),
    ISHA("العشاء")
}

enum class CalculationMethod(
    val id: String,
    val labelAr: String,
    val fajrAngle: Double,
    val ishaAngle: Double,
    val ishaIntervalMinutes: Int? = null
) {
    UMM_AL_QURA("UMM_AL_QURA", "أم القرى", 18.5, 0.0, ishaIntervalMinutes = 90),
    EGYPTIAN("EGYPTIAN", "الهيئة المصرية العامة للمساحة", 19.5, 17.5),
    MWL("MWL", "رابطة العالم الإسلامي", 18.0, 17.0),
    ISNA("ISNA", "أمريكا الشمالية (ISNA)", 15.0, 15.0),
    KARACHI("KARACHI", "جامعة العلوم الإسلامية بكراتشي", 18.0, 18.0),
    GULF("GULF", "الخليج", 19.5, 0.0, ishaIntervalMinutes = 90),
    DUBAI("DUBAI", "دبي", 18.2, 18.2);

    companion object {
        fun fromId(id: String): CalculationMethod = entries.firstOrNull { it.id == id } ?: UMM_AL_QURA
    }
}

enum class Madhhab(val id: String, val labelAr: String, val shadowFactor: Double) {
    SHAFI("SHAFI", "الشافعي / الجمهور", 1.0),
    HANAFI("HANAFI", "الحنفي", 2.0);

    companion object {
        fun fromId(id: String): Madhhab = entries.firstOrNull { it.id == id } ?: SHAFI
    }
}

enum class HighLatitudeRule(val id: String, val labelAr: String) {
    MIDDLE_OF_THE_NIGHT("MIDDLE_OF_THE_NIGHT", "منتصف الليل"),
    SEVENTH_OF_THE_NIGHT("SEVENTH_OF_THE_NIGHT", "سُبع الليل"),
    TWILIGHT_ANGLE("TWILIGHT_ANGLE", "زاوية الشفق");

    companion object {
        fun fromId(id: String): HighLatitudeRule = entries.firstOrNull { it.id == id } ?: MIDDLE_OF_THE_NIGHT
    }
}

enum class PrayerStatus(val labelAr: String) {
    UPCOMING("قادمة"),
    NOW("حان وقت الصلاة"),
    ENDED("انتهى وقتها")
}

data class CalculatedPrayer(
    val key: PrayerKey,
    val baseEpochMillis: Long,
    val adjustedEpochMillis: Long,
    val minuteOffset: Int,
    val status: PrayerStatus,
    val isNext: Boolean
)

data class DayPrayerSchedule(
    val prayers: List<CalculatedPrayer>,
    val nextPrayer: CalculatedPrayer,
    val previousPrayerMillis: Long,
    val timeZoneId: String
)

/**
 * Pure-Kotlin offline astronomical prayer-time calculation engine.
 * Based on standard solar position equations (NOAA / Meeus) matching Adhan conventions.
 * Calculated timetable only — not claimed to be an official government timetable.
 */
object PrayerCalculator {

    fun calculateDay(
        nowMillis: Long,
        latitude: Double,
        longitude: Double,
        timeZoneId: String,
        methodId: String,
        madhhabId: String,
        highLatitudeRuleId: String,
        configs: List<PrayerConfigEntity>
    ): DayPrayerSchedule {
        val tz = TimeZone.getTimeZone(timeZoneId)
        val cal = Calendar.getInstance(tz).apply { timeInMillis = nowMillis }
        val method = CalculationMethod.fromId(methodId)
        val madhhab = Madhhab.fromId(madhhabId)
        val highLat = HighLatitudeRule.fromId(highLatitudeRuleId)
        val configMap = configs.associateBy { it.prayerKey }

        val todayTimes = computeBaseMillis(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH),
            lat = latitude,
            lon = longitude,
            tz = tz,
            method = method,
            madhhab = madhhab,
            highLat = highLat
        )

        val entries = PrayerKey.entries.map { key ->
            val offset = configMap[key.name]?.minuteOffset ?: 0
            val base = todayTimes.getValue(key)
            val adj = base + offset * 60_000L
            val diff = nowMillis - adj
            val status = when {
                diff < 0 -> PrayerStatus.UPCOMING
                diff <= 10 * 60_000L -> PrayerStatus.NOW
                else -> PrayerStatus.ENDED
            }
            CalculatedPrayer(
                key = key,
                baseEpochMillis = base,
                adjustedEpochMillis = adj,
                minuteOffset = offset,
                status = status,
                isNext = false
            )
        }

        val nextIdx = entries.indexOfFirst { !it.key.isSunrise && it.adjustedEpochMillis > nowMillis }
            .let { if (it != -1) it else entries.indexOfFirst { p -> p.key == PrayerKey.FAJR && p.adjustedEpochMillis > nowMillis } }

        val finalEntries: List<CalculatedPrayer>
        val nextPrayer: CalculatedPrayer
        val prevMillis: Long

        if (nextIdx != -1) {
            finalEntries = entries.mapIndexed { idx, p -> p.copy(isNext = idx == nextIdx) }
            nextPrayer = finalEntries[nextIdx]
            prevMillis = finalEntries.lastOrNull { it.adjustedEpochMillis <= nowMillis }?.adjustedEpochMillis
                ?: (nextPrayer.adjustedEpochMillis - 6 * 3_600_000L)
        } else {
            // Next prayer is tomorrow's Fajr
            val tomorrowCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) }
            val tomorrowTimes = computeBaseMillis(
                year = tomorrowCal.get(Calendar.YEAR),
                month = tomorrowCal.get(Calendar.MONTH) + 1,
                day = tomorrowCal.get(Calendar.DAY_OF_MONTH),
                lat = latitude,
                lon = longitude,
                tz = tz,
                method = method,
                madhhab = madhhab,
                highLat = highLat
            )
            val fajrOffset = configMap[PrayerKey.FAJR.name]?.minuteOffset ?: 0
            val fajrBase = tomorrowTimes.getValue(PrayerKey.FAJR)
            val fajrAdj = fajrBase + fajrOffset * 60_000L
            finalEntries = entries
            nextPrayer = CalculatedPrayer(
                key = PrayerKey.FAJR,
                baseEpochMillis = fajrBase,
                adjustedEpochMillis = fajrAdj,
                minuteOffset = fajrOffset,
                status = PrayerStatus.UPCOMING,
                isNext = true
            )
            prevMillis = entries.last().adjustedEpochMillis
        }

        return DayPrayerSchedule(
            prayers = finalEntries,
            nextPrayer = nextPrayer,
            previousPrayerMillis = prevMillis,
            timeZoneId = timeZoneId
        )
    }

    private fun computeBaseMillis(
        year: Int,
        month: Int,
        day: Int,
        lat: Double,
        lon: Double,
        tz: TimeZone,
        method: CalculationMethod,
        madhhab: Madhhab,
        highLat: HighLatitudeRule
    ): Map<PrayerKey, Long> {
        val jd = julianDate(year, month, day) - lon / (15.0 * 24.0)
        val (decl, eqTime) = sunPosition(jd)

        val dayStartCal = Calendar.getInstance(tz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val tzOffsetHours = tz.getOffset(dayStartCal.timeInMillis) / 3_600_000.0
        val dhuhr = fixHour(12.0 + tzOffsetHours - lon / 15.0 - eqTime)

        val sunriseDiff = hourAngleDiff(lat, decl, -0.8333)
        val sunrise = if (sunriseDiff.isNaN()) dhuhr - 6.0 else dhuhr - sunriseDiff
        val maghrib = if (sunriseDiff.isNaN()) dhuhr + 6.0 else dhuhr + sunriseDiff

        val nightHours = fixHour(24.0 - (maghrib - sunrise))

        val fajrDiff = hourAngleDiff(lat, decl, -method.fajrAngle)
        var fajr = if (fajrDiff.isNaN()) Double.NaN else dhuhr - fajrDiff
        if (fajr.isNaN() || (sunrise - fajr) > highLatPortion(nightHours, method.fajrAngle, highLat)) {
            fajr = sunrise - highLatPortion(nightHours, method.fajrAngle, highLat)
        }

        val asrAlt = atan(1.0 / (madhhab.shadowFactor + tan(Math.toRadians(abs(lat - decl)))))
        val asrDiff = hourAngleDiff(lat, decl, Math.toDegrees(asrAlt))
        val asr = if (asrDiff.isNaN()) dhuhr + 3.5 else dhuhr + asrDiff

        var isha = if (method.ishaIntervalMinutes != null) {
            maghrib + method.ishaIntervalMinutes / 60.0
        } else {
            val ishaDiff = hourAngleDiff(lat, decl, -method.ishaAngle)
            if (ishaDiff.isNaN()) Double.NaN else dhuhr + ishaDiff
        }
        if (method.ishaIntervalMinutes == null &&
            (isha.isNaN() || (isha - maghrib) > highLatPortion(nightHours, method.ishaAngle, highLat))
        ) {
            isha = maghrib + highLatPortion(nightHours, method.ishaAngle, highLat)
        }

        fun hoursToMillis(h: Double): Long {
            val totalSeconds = (fixHour(h) * 3600.0).roundToLong()
            return dayStartCal.timeInMillis + totalSeconds * 1000L
        }

        return mapOf(
            PrayerKey.FAJR to hoursToMillis(fajr),
            PrayerKey.SUNRISE to hoursToMillis(sunrise),
            PrayerKey.DHUHR to hoursToMillis(dhuhr),
            PrayerKey.ASR to hoursToMillis(asr),
            PrayerKey.MAGHRIB to hoursToMillis(maghrib),
            PrayerKey.ISHA to hoursToMillis(isha)
        )
    }

    private fun highLatPortion(nightHours: Double, angle: Double, rule: HighLatitudeRule): Double {
        return when (rule) {
            HighLatitudeRule.MIDDLE_OF_THE_NIGHT -> nightHours / 2.0
            HighLatitudeRule.SEVENTH_OF_THE_NIGHT -> nightHours / 7.0
            HighLatitudeRule.TWILIGHT_ANGLE -> (angle / 60.0) * nightHours
        }
    }

    private fun hourAngleDiff(lat: Double, decl: Double, altDeg: Double): Double {
        val latRad = Math.toRadians(lat)
        val declRad = Math.toRadians(decl)
        val altRad = Math.toRadians(altDeg)
        val cosH = (sin(altRad) - sin(latRad) * sin(declRad)) / (cos(latRad) * cos(declRad))
        if (cosH < -1.0 || cosH > 1.0) return Double.NaN
        return Math.toDegrees(acos(cosH)) / 15.0
    }

    private fun sunPosition(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * sin(Math.toRadians(g)) + 0.020 * sin(Math.toRadians(2 * g)))
        val e = 23.439 - 0.00000036 * d

        val raRad = atan2(cos(Math.toRadians(e)) * sin(Math.toRadians(l)), cos(Math.toRadians(l)))
        val ra = fixHour(Math.toDegrees(raRad) / 15.0)
        val decl = Math.toDegrees(asin(sin(Math.toRadians(e)) * sin(Math.toRadians(l))))
        val eqTime = q / 15.0 - fixHour(ra)
        val normalizedEq = when {
            eqTime > 12.0 -> eqTime - 24.0
            eqTime < -12.0 -> eqTime + 24.0
            else -> eqTime
        }
        return decl to normalizedEq
    }

    private fun julianDate(year: Int, month: Int, day: Int): Double {
        var y = year
        var m = month
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
    }

    private fun fixAngle(a: Double): Double {
        var r = a % 360.0
        if (r < 0) r += 360.0
        return r
    }

    private fun fixHour(h: Double): Double {
        var r = h % 24.0
        if (r < 0) r += 24.0
        return r
    }
}
