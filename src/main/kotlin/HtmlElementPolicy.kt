package htmlfeed

import org.jsoup.nodes.Element

/** Shared HTML element checks for field suggestions and extraction. */
internal object HtmlElementPolicy {
    data class DateSource(
        val raw: String?,
        val epochMillis: Long?,
        val rejectedRaw: String?,
    )

    fun isDecorativeProfileImage(image: Element, item: Element): Boolean {
        var current: Element? = image
        while (current != null && current !== item) {
            val semanticValues = buildList {
                add(current.tagName())
                add(current.id())
                addAll(current.classNames())
                add(current.attr("role"))
                add(current.attr("rel"))
            }
            if (semanticValues.any(::hasProfileSemanticToken)) return true
            current = current.parent()
        }
        return false
    }

    fun selectDateSource(element: Element): DateSource {
        val candidates = listOf(element.attr("datetime"), element.attr("title"), element.text())
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
        for (raw in candidates) {
            val epochMillis = DateParser.toEpochMillis(raw)
            if (epochMillis != null) return DateSource(raw, epochMillis, rejectedRaw = null)
        }
        return DateSource(raw = null, epochMillis = null, rejectedRaw = candidates.firstOrNull())
    }

    private fun hasProfileSemanticToken(value: String): Boolean {
        val tokens = value.lowercase().split(Regex("[^a-z0-9]+"))
        return tokens.any { it in PROFILE_IMAGE_REGION_TOKENS }
    }

    private val PROFILE_IMAGE_REGION_TOKENS = setOf("author", "writer", "avatar", "profile")
}
