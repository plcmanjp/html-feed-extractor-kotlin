package htmlfeed

/**
 * Normalizes extracted text and removes markup.
 *
 * cleanText limits the input it normalizes.
 */
object TextSanitizer {
    /** Maximum input length for [cleanText]. Truncation can cut through a tag in very long input. */
    private const val CLEAN_TEXT_MAX = 100_000

    private val HTML_TAG = Regex("<[^>]*>")

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"",
        "apos" to "'", "nbsp" to " ",
    )

    /** Decodes HTML entities and leaves control characters in place. */
    fun unescapeHtml(input: String): String {
        if (input.indexOf('&') < 0) return input
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '&') {
                val last = i + minOf(12, input.lastIndex - i)
                val semi = ((i + 1)..last).firstOrNull { input[it] == ';' }
                if (semi != null) {
                    val body = input.substring(i + 1, semi)
                    val decoded = decodeEntity(body)
                    if (decoded != null) {
                        out.append(decoded)
                        i = semi + 1
                        continue
                    }
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun decodeEntity(body: String): String? {
        if (body.isEmpty()) return null
        if (body[0] == '#') {
            val code = if (body.length > 1 && (body[1] == 'x' || body[1] == 'X')) {
                body.substring(2).toIntOrNull(16)
            } else {
                body.substring(1).toIntOrNull()
            } ?: return null
            if (code < 0 || code > 0x10FFFF) return null
            return try {
                String(Character.toChars(code))
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        return NAMED_ENTITIES[body]
    }

    /**
     * Caps the input length, decodes HTML entities, strips tags, and trims surrounding whitespace.
     */
    fun cleanText(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        val capped = if (input.length > CLEAN_TEXT_MAX) input.substring(0, CLEAN_TEXT_MAX) else input
        val unescaped = unescapeHtml(capped)
        val stripped = HTML_TAG.replace(unescaped, "")
        return stripped.trim()
    }
}
