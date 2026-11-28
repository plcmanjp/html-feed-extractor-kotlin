package htmlfeed

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Finds DOM nodes by element text and returns paths accepted by [SelectorCandidateBuilder]. */
object TextNodeSearch {
    const val MAX_RESULTS = 20
    const val MAX_QUERY_LENGTH = 200

    data class Match(val text: String, val nodePath: String)

    fun search(html: String, query: String, limit: Int = MAX_RESULTS): List<Match> {
        val needle = TextSanitizer.cleanText(query).take(MAX_QUERY_LENGTH)
        if (html.isEmpty() || needle.isBlank() || limit <= 0) return emptyList()
        val document = try { Jsoup.parse(html) } catch (_: Exception) { return emptyList() }
        return document.getAllElements()
            .asSequence()
            .mapNotNull { element -> match(element, needle) }
            .distinctBy { it.nodePath }
            .take(limit.coerceAtMost(MAX_RESULTS))
            .toList()
    }

    private fun match(element: Element, needle: String): Match? {
        val text = TextSanitizer.cleanText(element.ownText())
        if (!text.contains(needle, ignoreCase = true)) return null
        return Match(text.take(200), nodePath(element))
    }

    private fun nodePath(element: Element): String {
        val segments = mutableListOf<String>()
        var current: Element? = element
        while (current != null && current !is Document) {
            val parent = current.parent()
            val siblings = parent?.children()?.filter { it.tagName() == current.tagName() }.orEmpty()
            val index = siblings.indexOf(current).coerceAtLeast(0)
            segments += if (index == 0) current.tagName() else "${current.tagName()}[$index]"
            current = parent
        }
        return segments.asReversed().joinToString(">")
    }
}
