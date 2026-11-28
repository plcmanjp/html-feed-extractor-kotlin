package htmlfeed

import java.net.URI

/**
 * Resolves relative item and image URLs against a base URL.
 *
 * Resolution rules:
 * Protocol-relative URLs use HTTPS. Absolute HTTP and HTTPS URLs pass through.
 * Remaining values are resolved against the base URL, subject to the image guard and scheme check.
 */
object UrlResolver {

    /** Resolves a link against the base URL and returns null unless the result uses HTTP or HTTPS. */
    fun resolveLink(base: String?, raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val absolute = when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("http://", ignoreCase = true) ||
                value.startsWith("https://", ignoreCase = true) -> value
            else -> join(base, value) ?: return null
        }
        return if (UrlPolicy.isAllowed(absolute)) absolute else null
    }

    /**
     * Resolves an image URL and returns null unless the result uses HTTP or HTTPS.
     * With [httpGuard] enabled, inputs starting with `http` are checked without resolving against [base].
     */
    fun resolveImage(base: String?, raw: String?, httpGuard: Boolean): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val absolute = when {
            value.startsWith("//") -> "https:$value"
            httpGuard && value.startsWith("http", ignoreCase = true) -> value
            value.startsWith("http://", ignoreCase = true) ||
                value.startsWith("https://", ignoreCase = true) -> value
            else -> join(base, value) ?: return null
        }
        return if (UrlPolicy.isAllowed(absolute)) absolute else null
    }

    /** Resolves a relative URI against a valid base, or returns null. */
    private fun join(base: String?, relative: String): String? {
        val b = base?.trim().orEmpty()
        if (b.isEmpty()) return null
        return try {
            val resolved = URI(b).resolve(relative)
            resolved.toString()
        } catch (_: Exception) {
            null
        }
    }
}
