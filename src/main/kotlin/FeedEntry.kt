package htmlfeed

import java.security.MessageDigest

/**
 * An extracted entry with a required title and link. Summary, image, author, and date are optional.
 *
 * [id] identifies the same entry across refreshes, using the link if no source ID is available.
 * [link] is the canonical absolute URL. [contentHash] is the first 16 bytes of a SHA-256 digest
 * encoded in hexadecimal, used to detect content changes and avoid duplicate updates.
 *
 * The parser uses [of] to normalize fields, assign the ID, and calculate the hash consistently.
 */
data class FeedEntry(
    val id: String,
    val title: String,
    val link: String,
    val summary: String? = null,
    val imageUrl: String? = null,
    val author: String? = null,
    val publishedAtEpochMillis: Long? = null,
    val contentHash: String,
) {
    init {
        require(id.isNotBlank()) { "id must not be blank" }
        require(title.isNotBlank()) { "title must not be blank" }
        require(link.isNotBlank()) { "link must not be blank" }
        require(contentHash.isNotBlank()) { "contentHash must not be blank" }
    }

    companion object {
        /** Maximum summary length in UTF-16 code units. */
        const val MAX_SUMMARY_LENGTH = 2000

        /**
         * Truncates the summary to [MAX_SUMMARY_LENGTH] UTF-16 code units.
         * If the cut would split a surrogate pair, it stops one code unit earlier.
         */
        fun truncateSummary(input: String): String {
            if (input.length <= MAX_SUMMARY_LENGTH) return input
            var end = MAX_SUMMARY_LENGTH
            if (Character.isHighSurrogate(input[end - 1])) end -= 1
            return input.substring(0, end)
        }

        /**
         * Creates a normalized entry, using [link] as the stable ID when [rawId] is blank or null.
         * Truncates [summary] before hashing so the hash reflects the stored content.
         */
        fun of(
            title: String,
            link: String,
            rawId: String? = null,
            summary: String? = null,
            imageUrl: String? = null,
            author: String? = null,
            publishedAtEpochMillis: Long? = null,
        ): FeedEntry {
            val safeTitle = title.trim()
            val safeLink = link.trim()
            val stableId = rawId?.trim()?.takeIf { it.isNotBlank() } ?: safeLink
            val safeSummary = summary?.trim()?.takeIf { it.isNotBlank() }?.let(::truncateSummary)
            val safeImageUrl = imageUrl?.trim()?.takeIf { it.isNotBlank() }
            val safeAuthor = author?.trim()?.takeIf { it.isNotBlank() }
            return FeedEntry(
                id = stableId,
                title = safeTitle,
                link = safeLink,
                summary = safeSummary,
                imageUrl = safeImageUrl,
                author = safeAuthor,
                publishedAtEpochMillis = publishedAtEpochMillis,
                contentHash = contentHash(
                    title = safeTitle,
                    link = safeLink,
                    summary = safeSummary,
                    imageUrl = safeImageUrl,
                    author = safeAuthor,
                    publishedAtEpochMillis = publishedAtEpochMillis,
                ),
            )
        }

        /**
         * Hashes the title, link, summary, image URL, author, and publication date with SHA-256.
         * Returns the first 16 bytes in hexadecimal for change detection across refreshes.
         *
         * Encodes null as `-1:`. Other values use their UTF-16 length, a colon, and the value.
         * The length prefix preserves field boundaries even when values contain colons or control
         * characters, and distinguishes null from an empty string.
         */
        fun contentHash(
            title: String,
            link: String,
            summary: String?,
            imageUrl: String?,
            author: String?,
            publishedAtEpochMillis: Long?,
        ): String {
            val payload = buildString {
                appendField(title.trim())
                appendField(link.trim())
                appendField(summary?.trim())
                appendField(imageUrl?.trim())
                appendField(author?.trim())
                appendField(publishedAtEpochMillis?.toString())
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(32)
            for (i in 0 until 16) {
                val b = digest[i].toInt() and 0xff
                sb.append("0123456789abcdef"[b ushr 4])
                sb.append("0123456789abcdef"[b and 0x0f])
            }
            return sb.toString()
        }

        /** Appends a field using the length-prefixed encoding described in [contentHash]. */
        private fun StringBuilder.appendField(value: String?) {
            if (value == null) {
                append("-1:")
            } else {
                append(value.length).append(':').append(value)
            }
        }
    }
}
