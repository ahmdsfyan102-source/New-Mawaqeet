package com.example.data.local

/**
 * Arabic & English search normalization helper for offline GeoNames lookup.
 * Produces safe query variants (without diacritics/tatweel, unified alef/ta-marbuta/ya,
 * optional definite article "ال", and ASCII lowercase) so users find cities regardless
 * of spelling variation.
 */
object ArabicSearchNormalizer {
    private val DIACRITICS_REGEX = Regex("[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    fun normalize(input: String): String {
        if (input.isBlank()) return ""
        val stripped = DIACRITICS_REGEX.replace(input.trim(), "")
        val sb = StringBuilder(stripped.length)
        for (ch in stripped) {
            val mapped = when (ch) {
                'أ', 'إ', 'آ', 'ٱ', 'ٲ', 'ٳ' -> 'ا'
                'ة' -> 'ه'
                'ى' -> 'ي'
                'ؤ' -> 'و'
                'ئ' -> 'ي'
                else -> ch.lowercaseChar()
            }
            sb.append(mapped)
        }
        return MULTI_SPACE_REGEX.replace(sb.toString(), " ").trim()
    }

    /**
     * Generates a compact ordered list of query variants for SQLite LIKE matching against
     * GeoNames rows that store standard Arabic spellings (e.g., القاهرة, الإسكندرية).
     */
    fun buildQueryVariants(rawQuery: String): List<String> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return emptyList()

        val variants = LinkedHashSet<String>()
        variants.add(trimmed)

        val strippedDiacritics = DIACRITICS_REGEX.replace(trimmed, "").trim()
        if (strippedDiacritics.isNotEmpty()) variants.add(strippedDiacritics)

        val norm = normalize(trimmed)
        if (norm.isNotEmpty()) variants.add(norm)

        // Common Arabic spelling bridges for GeoNames alternateNames
        val current = variants.toList()
        for (v in current) {
            if (v.startsWith("ال") && v.length > 3) {
                variants.add(v.removePrefix("ال"))
            }
            if (v.startsWith("ا") && !v.startsWith("ال") && v.length > 2) {
                variants.add("إ" + v.substring(1))
                variants.add("أ" + v.substring(1))
            }
            if (v.startsWith("الا") && v.length > 4) {
                variants.add("الإ" + v.substring(3))
                variants.add("الأ" + v.substring(3))
            }
            if (v.endsWith("ه") && v.length > 2) {
                variants.add(v.dropLast(1) + "ة")
            } else if (v.endsWith("ة") && v.length > 2) {
                variants.add(v.dropLast(1) + "ه")
            }
            if (v.endsWith("ي") && v.length > 2) {
                variants.add(v.dropLast(1) + "ى")
            }
        }
        return variants.filter { it.isNotBlank() }.take(8)
    }

    fun rankScore(place: GeoPlaceEntity, normalizedQuery: String): Int {
        if (normalizedQuery.isEmpty()) return 0
        val nameN = normalize(place.name)
        val arabicNameN = normalize(place.arabicName)
        val asciiN = normalize(place.asciiName)
        val countryN = normalize(place.countryName)
        val altsN = normalize(place.alternateNames)

        return when {
            nameN == normalizedQuery || arabicNameN == normalizedQuery || asciiN == normalizedQuery -> 1000
            altsN.split(',').any { it.trim() == normalizedQuery } -> 900
            nameN.startsWith(normalizedQuery) || arabicNameN.startsWith(normalizedQuery) || asciiN.startsWith(normalizedQuery) -> 700
            altsN.split(',').any { it.trim().startsWith(normalizedQuery) } -> 600
            nameN.contains(normalizedQuery) || arabicNameN.contains(normalizedQuery) || asciiN.contains(normalizedQuery) -> 400
            altsN.contains(normalizedQuery) -> 300
            countryN.contains(normalizedQuery) -> 150
            else -> 50
        }
    }
}
