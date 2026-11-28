package htmlfeed

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * Parses feed dates in RSS (RFC 822/1123) and Atom (RFC 3339/ISO 8601) formats.
 * Returns null when parsing fails.
 */
object DateParser {

    private val HINDI_MONTHS = mapOf(
        "जनवरी" to 1, "फ़रवरी" to 2, "फरवरी" to 2, "मार्च" to 3,
        "अप्रैल" to 4, "मई" to 5, "जून" to 6, "जुलाई" to 7, "अगस्त" to 8,
        "सितंबर" to 9, "सितम्बर" to 9, "अक्टूबर" to 10, "अक्तूबर" to 10,
        "नवंबर" to 11, "नवम्बर" to 11, "दिसंबर" to 12, "दिसम्बर" to 12,
    )
    private val HINDI_RSS_DATE = Regex("^(\\d{1,2})\\s+(\\S+)\\s+(\\d{4})\\s+(\\d{2}:\\d{2}:\\d{2})\\s+([+-]\\d{4})$")
    private val HINDI_RSS_FORMATTER = DateTimeFormatter.ofPattern("d M uuuu HH:mm:ss xx", Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT)

    private val RSS_FORMATTERS = listOf(
        DateTimeFormatter.RFC_1123_DATE_TIME,
        // Accept RSS variants such as a single-digit day or an omitted weekday.
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss zzz", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss Z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss Z", Locale.ENGLISH),
    )

    private val LOCAL_DATE_TIME_FORMATTERS = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT),
    )

    /** Returns milliseconds since the Unix epoch, or null if parsing fails. */
    fun toEpochMillis(raw: String?): Long? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null

        // Atom / ISO-8601
        try {
            return OffsetDateTime.parse(value).toInstant().toEpochMilli()
        } catch (_: Exception) {
        }
        try {
            return Instant.parse(value).toEpochMilli()
        } catch (_: Exception) {
        }

        // Interpret HTML timestamps without a time zone in the system's local time zone.
        for (fmt in LOCAL_DATE_TIME_FORMATTERS) {
            try {
                return LocalDateTime.parse(value, fmt)
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            } catch (_: Exception) {
            }
        }

        // RSS / RFC822
        for (fmt in RSS_FORMATTERS) {
            try {
                return ZonedDateTime.parse(value, fmt).toInstant().toEpochMilli()
            } catch (_: Exception) {
            }
        }
        // Some Hindi RSS publishers localize the month without changing the numeric offset.
        // Match the complete timestamp and reject invalid calendar dates; never infer a timezone.
        val hindi = HINDI_RSS_DATE.matchEntire(value) ?: return null
        val month = HINDI_MONTHS[hindi.groupValues[2]] ?: return null
        val normalized = "${hindi.groupValues[1]} $month ${hindi.groupValues[3]} ${hindi.groupValues[4]} ${hindi.groupValues[5]}"
        return runCatching { OffsetDateTime.parse(normalized, HINDI_RSS_FORMATTER).toInstant().toEpochMilli() }.getOrNull()
    }
}
