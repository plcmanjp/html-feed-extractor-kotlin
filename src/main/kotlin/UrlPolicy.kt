package htmlfeed

/**
 * Allows URLs with the HTTP or HTTPS scheme.
 */
object UrlPolicy {
    private val allowedSchemes = setOf("http", "https")

    fun isAllowed(url: String): Boolean {
        val trimmed = url.trim()
        val scheme = trimmed.substringBefore("://", missingDelimiterValue = "").lowercase()
        return scheme in allowedSchemes
    }
}
