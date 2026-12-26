package com.example.data.local

data class CityRecord(
    val nameAr: String,
    val nameEn: String,
    val countryAr: String,
    val countryEn: String,
    val latitude: Double,
    val longitude: Double,
    val timeZoneId: String,
    val regionNote: String = ""
)

/**
 * Offline bundled city reference dataset (GeoNames-derived coordinates & IANA TZDB IDs).
 * Works completely without internet access.
 */
object CitiesDataset {
    val cities: List<CityRecord> = listOf(
        // Saudi Arabia
        CityRecord("مكة المكرمة", "Makkah", "المملكة العربية السعودية", "Saudi Arabia", 21.4225, 39.8262, "Asia/Riyadh"),
        CityRecord("المدينة المنورة", "Madinah", "المملكة العربية السعودية", "Saudi Arabia", 24.4672, 39.6112, "Asia/Riyadh"),
        CityRecord("الرياض", "Riyadh", "المملكة العربية السعودية", "Saudi Arabia", 24.7136, 46.6753, "Asia/Riyadh"),
        CityRecord("جدة", "Jeddah", "المملكة العربية السعودية", "Saudi Arabia", 21.4858, 39.1925, "Asia/Riyadh"),
        CityRecord("الدمام", "Dammam", "المملكة العربية السعودية", "Saudi Arabia", 26.4207, 50.0888, "Asia/Riyadh"),
        CityRecord("الخبر", "Khobar", "المملكة العربية السعودية", "Saudi Arabia", 26.2172, 50.1971, "Asia/Riyadh"),
        CityRecord("الطائف", "Taif", "المملكة العربية السعودية", "Saudi Arabia", 21.2703, 40.4158, "Asia/Riyadh"),
        CityRecord("أبها", "Abha", "المملكة العربية السعودية", "Saudi Arabia", 18.2164, 42.5053, "Asia/Riyadh"),
        CityRecord("تبوك", "Tabuk", "المملكة العربية السعودية", "Saudi Arabia", 28.3838, 36.5550, "Asia/Riyadh"),
        CityRecord("بريدة", "Buraidah", "المملكة العربية السعودية", "Saudi Arabia", 26.3260, 43.9750, "Asia/Riyadh"),
        CityRecord("حائل", "Hail", "المملكة العربية السعودية", "Saudi Arabia", 27.5114, 41.7208, "Asia/Riyadh"),
        CityRecord("جازان", "Jazan", "المملكة العربية السعودية", "Saudi Arabia", 16.8892, 42.5511, "Asia/Riyadh"),
        CityRecord("نجران", "Najran", "المملكة العربية السعودية", "Saudi Arabia", 17.4924, 44.1277, "Asia/Riyadh"),
        CityRecord("الأحساء", "Al-Ahsa", "المملكة العربية السعودية", "Saudi Arabia", 25.3800, 49.5888, "Asia/Riyadh"),
        // Egypt
        CityRecord("القاهرة", "Cairo", "مصر", "Egypt", 30.0444, 31.2357, "Africa/Cairo"),
        CityRecord("الإسكندرية", "Alexandria", "مصر", "Egypt", 31.2001, 29.9187, "Africa/Cairo"),
        CityRecord("الجيزة", "Giza", "مصر", "Egypt", 30.0131, 31.2089, "Africa/Cairo"),
        CityRecord("المنصورة", "Mansoura", "مصر", "Egypt", 31.0409, 31.3785, "Africa/Cairo"),
        CityRecord("طنطا", "Tanta", "مصر", "Egypt", 30.7865, 31.0004, "Africa/Cairo"),
        CityRecord("الزقازيق", "Zagazig", "مصر", "Egypt", 30.5877, 31.5020, "Africa/Cairo"),
        CityRecord("أسيوط", "Asyut", "مصر", "Egypt", 27.1783, 31.1859, "Africa/Cairo"),
        CityRecord("الأقصر", "Luxor", "مصر", "Egypt", 25.6872, 32.6396, "Africa/Cairo"),
        CityRecord("أسوان", "Aswan", "مصر", "Egypt", 24.0889, 32.8998, "Africa/Cairo"),
        CityRecord("بورسعيد", "Port Said", "مصر", "Egypt", 31.2653, 32.3019, "Africa/Cairo"),
        CityRecord("السويس", "Suez", "مصر", "Egypt", 29.9668, 32.5498, "Africa/Cairo"),
        CityRecord("الإسماعيلية", "Ismailia", "مصر", "Egypt", 30.5965, 32.2715, "Africa/Cairo"),
        CityRecord("سوهاج", "Sohag", "مصر", "Egypt", 26.5591, 31.6957, "Africa/Cairo"),
        CityRecord("الفيوم", "Fayoum", "مصر", "Egypt", 29.3084, 30.8428, "Africa/Cairo"),
        CityRecord("بني سويف", "Beni Suef", "مصر", "Egypt", 29.0661, 31.0994, "Africa/Cairo"),
        CityRecord("المنيا", "Minya", "مصر", "Egypt", 28.0871, 30.7618, "Africa/Cairo"),
        CityRecord("قنا", "Qena", "مصر", "Egypt", 26.1551, 32.7160, "Africa/Cairo"),
        CityRecord("الغردقة", "Hurghada", "مصر", "Egypt", 27.2579, 33.8116, "Africa/Cairo"),
        CityRecord("شرم الشيخ", "Sharm El Sheikh", "مصر", "Egypt", 27.9158, 34.3300, "Africa/Cairo"),
        // UAE
        CityRecord("دبي", "Dubai", "الإمارات العربية المتحدة", "UAE", 25.2048, 55.2708, "Asia/Dubai"),
        CityRecord("أبوظبي", "Abu Dhabi", "الإمارات العربية المتحدة", "UAE", 24.4539, 54.3773, "Asia/Dubai"),
        CityRecord("الشارقة", "Sharjah", "الإمارات العربية المتحدة", "UAE", 25.3463, 55.4209, "Asia/Dubai"),
        CityRecord("عجمان", "Ajman", "الإمارات العربية المتحدة", "UAE", 25.4052, 55.5136, "Asia/Dubai"),
        CityRecord("العين", "Al Ain", "الإمارات العربية المتحدة", "UAE", 24.1302, 55.8023, "Asia/Dubai"),
        // Gulf
        CityRecord("مدينة الكويت", "Kuwait City", "الكويت", "Kuwait", 29.3759, 47.9774, "Asia/Kuwait"),
        CityRecord("الدوحة", "Doha", "قطر", "Qatar", 25.2854, 51.5310, "Asia/Qatar"),
        CityRecord("المنامة", "Manama", "البحرين", "Bahrain", 26.2285, 50.5860, "Asia/Bahrain"),
        CityRecord("مسقط", "Muscat", "سلطنة عُمان", "Oman", 23.5880, 58.3829, "Asia/Muscat"),
        CityRecord("صلالة", "Salalah", "سلطنة عُمان", "Oman", 17.0151, 54.0924, "Asia/Muscat"),
        // Levant & Iraq
        CityRecord("القدس", "Jerusalem", "فلسطين", "Palestine", 31.7683, 35.2137, "Asia/Jerusalem"),
        CityRecord("غزة", "Gaza", "فلسطين", "Palestine", 31.5017, 34.4668, "Asia/Gaza"),
        CityRecord("رام الله", "Ramallah", "فلسطين", "Palestine", 31.9038, 35.2034, "Asia/Hebron"),
        CityRecord("نابلس", "Nablus", "فلسطين", "Palestine", 32.2211, 35.2544, "Asia/Hebron"),
        CityRecord("عمّان", "Amman", "الأردن", "Jordan", 31.9454, 35.9284, "Asia/Amman"),
        CityRecord("إربد", "Irbid", "الأردن", "Jordan", 32.5568, 35.8469, "Asia/Amman"),
        CityRecord("دمشق", "Damascus", "سوريا", "Syria", 33.5138, 36.2765, "Asia/Damascus"),
        CityRecord("حلب", "Aleppo", "سوريا", "Syria", 36.2021, 37.1343, "Asia/Damascus"),
        CityRecord("بيروت", "Beirut", "لبنان", "Lebanon", 33.8938, 35.5018, "Asia/Beirut"),
        CityRecord("طرابلس", "Tripoli", "لبنان", "Lebanon", 34.4332, 35.8498, "Asia/Beirut", "الشمال"),
        CityRecord("بغداد", "Baghdad", "العراق", "Iraq", 33.3152, 44.3661, "Asia/Baghdad"),
        CityRecord("البصرة", "Basra", "العراق", "Iraq", 30.5085, 47.7804, "Asia/Baghdad"),
        CityRecord("الموصل", "Mosul", "العراق", "Iraq", 36.3350, 43.1189, "Asia/Baghdad"),
        CityRecord("أربيل", "Erbil", "العراق", "Iraq", 36.1911, 44.0092, "Asia/Baghdad"),
        // Yemen & Sudan
        CityRecord("صنعاء", "Sana'a", "اليمن", "Yemen", 15.3694, 44.1910, "Asia/Aden"),
        CityRecord("عدن", "Aden", "اليمن", "Yemen", 12.7855, 45.0187, "Asia/Aden"),
        CityRecord("تعز", "Taiz", "اليمن", "Yemen", 13.5779, 44.0178, "Asia/Aden"),
        CityRecord("الخرطوم", "Khartoum", "السودان", "Sudan", 15.5007, 32.5599, "Africa/Khartoum"),
        CityRecord("أم درمان", "Omdurman", "السودان", "Sudan", 15.6445, 32.4777, "Africa/Khartoum"),
        // North Africa
        CityRecord("طرابلس", "Tripoli", "ليبيا", "Libya", 32.8872, 13.1913, "Africa/Tripoli", "العاصمة"),
        CityRecord("بنغازي", "Benghazi", "ليبيا", "Libya", 32.1167, 20.0667, "Africa/Tripoli"),
        CityRecord("تونس", "Tunis", "تونس", "Tunisia", 36.8065, 10.1815, "Africa/Tunis"),
        CityRecord("صفاقس", "Sfax", "تونس", "Tunisia", 34.7406, 10.7603, "Africa/Tunis"),
        CityRecord("الجزائر", "Algiers", "الجزائر", "Algeria", 36.7538, 3.0588, "Africa/Algiers"),
        CityRecord("وهران", "Oran", "الجزائر", "Algeria", 35.6971, -0.6308, "Africa/Algiers"),
        CityRecord("قسنطينة", "Constantine", "الجزائر", "Algeria", 36.3650, 6.6147, "Africa/Algiers"),
        CityRecord("الرباط", "Rabat", "المغرب", "Morocco", 34.0209, -6.8416, "Africa/Casablanca"),
        CityRecord("الدار البيضاء", "Casablanca", "المغرب", "Morocco", 33.5731, -7.5898, "Africa/Casablanca"),
        CityRecord("مراكش", "Marrakesh", "المغرب", "Morocco", 31.6295, -7.9811, "Africa/Casablanca"),
        CityRecord("فاس", "Fes", "المغرب", "Morocco", 34.0181, -5.0078, "Africa/Casablanca"),
        CityRecord("طنجة", "Tangier", "المغرب", "Morocco", 35.7595, -5.8340, "Africa/Casablanca"),
        CityRecord("نواكشوط", "Nouakchott", "موريتانيا", "Mauritania", 18.0735, -15.9582, "Africa/Nouakchott"),
        // Islamic & World Cities
        CityRecord("إسطنبول", "Istanbul", "تركيا", "Turkey", 41.0082, 28.9784, "Europe/Istanbul"),
        CityRecord("أنقرة", "Ankara", "تركيا", "Turkey", 39.9334, 32.8597, "Europe/Istanbul"),
        CityRecord("كوالالمبور", "Kuala Lumpur", "ماليزيا", "Malaysia", 3.1390, 101.6869, "Asia/Kuala_Lumpur"),
        CityRecord("جاكرتا", "Jakarta", "إندونيسيا", "Indonesia", -6.2088, 106.8456, "Asia/Jakarta"),
        CityRecord("كراتشي", "Karachi", "باكستان", "Pakistan", 24.8607, 67.0011, "Asia/Karachi"),
        CityRecord("لاهور", "Lahore", "باكستان", "Pakistan", 31.5204, 74.3587, "Asia/Karachi"),
        CityRecord("إسلام آباد", "Islamabad", "باكستان", "Pakistan", 33.6844, 73.0479, "Asia/Karachi"),
        CityRecord("لندن", "London", "المملكة المتحدة", "United Kingdom", 51.5072, -0.1276, "Europe/London"),
        CityRecord("باريس", "Paris", "فرنسا", "France", 48.8566, 2.3522, "Europe/Paris"),
        CityRecord("برلين", "Berlin", "ألمانيا", "Germany", 52.5200, 13.4050, "Europe/Berlin"),
        CityRecord("أمستردام", "Amsterdam", "هولندا", "Netherlands", 52.3676, 4.9041, "Europe/Amsterdam"),
        CityRecord("روما", "Rome", "إيطاليا", "Italy", 41.9028, 12.4964, "Europe/Rome"),
        CityRecord("مدريد", "Madrid", "إسبانيا", "Spain", 40.4168, -3.7038, "Europe/Madrid"),
        CityRecord("نيويورك", "New York", "الولايات المتحدة", "United States", 40.7128, -74.0060, "America/New_York"),
        CityRecord("شيكاغو", "Chicago", "الولايات المتحدة", "United States", 41.8781, -87.6298, "America/Chicago"),
        CityRecord("لوس أنجلوس", "Los Angeles", "الولايات المتحدة", "United States", 34.0522, -118.2437, "America/Los_Angeles"),
        CityRecord("تورونتو", "Toronto", "كندا", "Canada", 43.6532, -79.3832, "America/Toronto"),
        CityRecord("سيدني", "Sydney", "أستراليا", "Australia", -33.8688, 151.2093, "Australia/Sydney")
    )

    val commonTimeZones: List<String> = listOf(
        "Asia/Riyadh", "Africa/Cairo", "Asia/Dubai", "Asia/Kuwait", "Asia/Qatar",
        "Asia/Bahrain", "Asia/Muscat", "Asia/Amman", "Asia/Jerusalem", "Asia/Gaza",
        "Asia/Damascus", "Asia/Beirut", "Asia/Baghdad", "Asia/Aden", "Africa/Khartoum",
        "Africa/Tripoli", "Africa/Tunis", "Africa/Algiers", "Africa/Casablanca",
        "Europe/Istanbul", "Asia/Karachi", "Asia/Kuala_Lumpur", "Asia/Jakarta",
        "Europe/London", "Europe/Paris", "Europe/Berlin", "America/New_York",
        "America/Chicago", "America/Los_Angeles", "America/Toronto", "Australia/Sydney", "UTC"
    )

    fun search(query: String): List<CityRecord> {
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) return cities
        return cities.filter {
            it.nameAr.contains(trimmed, ignoreCase = true) ||
                it.nameEn.lowercase().contains(trimmed) ||
                it.countryAr.contains(trimmed, ignoreCase = true) ||
                it.countryEn.lowercase().contains(trimmed)
        }
    }

    fun findNearest(lat: Double, lon: Double): CityRecord {
        return cities.minByOrNull { city ->
            val dLat = city.latitude - lat
            val dLon = city.longitude - lon
            dLat * dLat + dLon * dLon
        } ?: cities.first()
    }
}
