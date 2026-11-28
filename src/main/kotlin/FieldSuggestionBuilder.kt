package htmlfeed

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** Suggests relative field selectors using match rates across repeated items and semantic markup. */
object FieldSuggestionBuilder {
    const val MAX_ITEMS = 500
    private const val SAMPLE_LIMIT = 3

    data class Result(
        val mapping: VisualFieldMapping,
        val suggestions: List<FieldSuggestion>,
    )

    fun build(html: String, base: String?, itemSelector: String): Result {
        if (html.isEmpty() || itemSelector.isBlank()) return emptyResult()
        val document = try {
            if (base == null) Jsoup.parse(html) else Jsoup.parse(html, base)
        } catch (_: Exception) {
            return emptyResult()
        }
        val items = try {
            document.select(itemSelector).take(MAX_ITEMS)
        } catch (_: Exception) {
            return emptyResult()
        }
        if (items.isEmpty()) return emptyResult()

        val title = bestText(items, VisualField.TITLE, titleCandidates(items))
        val link = bestLink(items, linkCandidates(items))
        val image = bestImage(items, selectorCandidates(items, "img"))
        val content = bestText(
            items,
            VisualField.CONTENT,
            selectorCandidates(items, "p", "summary", "excerpt", "description", "content", "body"),
        )
        val author = bestText(
            items,
            VisualField.AUTHOR,
            selectorCandidates(items, null, "author", "byline", "writer", "creator", "nickname", "username", "nick"),
        )
        val date = bestDate(items, selectorCandidates(items, "time", "date", "time", "published", "updated"))
        val suggestions = listOf(title, link, image, content, author, date)
        return Result(
            mapping = VisualFieldMapping(
                title = title.selector,
                link = link.selector,
                image = image.selector,
                content = content.selector,
                author = author.selector,
                date = date.selector,
            ),
            suggestions = suggestions,
        )
    }

    private fun titleCandidates(items: List<Element>): List<String> = selectorCandidates(
        items,
        "h1,h2,h3,h4,h5,h6",
        "title",
        "headline",
        "subject",
        "name",
    ) + linkCandidates(items)

    private fun linkCandidates(items: List<Element>): List<String> = selectorCandidates(
        items,
        "a[href]",
        "title",
        "headline",
        "subject",
        "name",
    )

    /** Collects candidate tags and semantic classes and IDs from the DOM. */
    private fun selectorCandidates(
        items: List<Element>,
        tagSelector: String?,
        vararg semanticTokens: String,
    ): List<String> {
        val result = linkedSetOf<String>()
        if (tagSelector != null) {
            tagSelector.split(',').forEach { result += it.trim() }
        }
        for (item in items.take(30)) {
            for (element in item.getAllElements().drop(1).take(300)) {
                val tag = element.tagName()
                val id = element.id().takeIf(::safeCssName)
                val classes = element.classNames().filter(::safeCssName).sorted()
                val semantic = sequenceOf(element.id()) + element.classNames().asSequence()
                if (semantic.any { value -> semanticTokens.any { value.contains(it, ignoreCase = true) } }) {
                    if (id != null) result += "$tag#$id"
                    classes.forEach { cls ->
                        val container = "$tag.$cls"
                        result += container
                        if (element.children().any { it.tagName() == "a" && it.hasAttr("href") }) {
                            result += "$container > a[href]"
                        }
                        if (element.children().any { it.tagName() == "img" }) result += "$container > img"
                    }
                }
                if (tag == "a" && element.hasAttr("href")) {
                    classes.forEach { result += "a.$it" }
                }
                if (tag == "img") classes.forEach { result += "img.$it" }
            }
        }
        return result.toList().take(100)
    }

    private fun bestText(items: List<Element>, field: VisualField, selectors: List<String>): FieldSuggestion =
        choose(field, items, selectors) { item, selector ->
            val element: Element = item.selectFirst(selector) ?: return@choose null
            TextSanitizer.cleanText(element.text()).takeIf { it.isNotBlank() }
        }

    private fun bestLink(items: List<Element>, selectors: List<String>): FieldSuggestion =
        choose(VisualField.LINK, items, selectors) { item, selector ->
            val element: Element = item.selectFirst(selector) ?: return@choose null
            val raw = element.absUrl("href").ifBlank { element.attr("href") }
            UrlResolver.resolveLink(null, raw)
        }

    private fun bestImage(items: List<Element>, selectors: List<String>): FieldSuggestion =
        choose(VisualField.IMAGE, items, selectors) { item, selector ->
            item.select(selector).firstNotNullOfOrNull { element ->
                if (HtmlElementPolicy.isDecorativeProfileImage(element, item)) return@firstNotNullOfOrNull null
                listOf("data-src", "data-original", "src")
                    .firstNotNullOfOrNull { attr ->
                        val raw = element.absUrl(attr).ifBlank { element.attr(attr) }
                        UrlResolver.resolveImage(null, raw, httpGuard = true)
                    }
            }
        }

    private fun bestDate(items: List<Element>, selectors: List<String>): FieldSuggestion =
        choose(VisualField.DATE, items, selectors, dateBonus = true) { item, selector ->
            val element: Element = item.selectFirst(selector) ?: return@choose null
            HtmlElementPolicy.selectDateSource(element).raw
        }

    private fun choose(
        field: VisualField,
        items: List<Element>,
        selectors: List<String>,
        dateBonus: Boolean = false,
        extract: (item: Element, selector: String) -> String?,
    ): FieldSuggestion {
        data class Scored(val selector: String, val values: List<String>, val score: Int, val parsedDates: Int)
        val scored = selectors.distinct().mapNotNull { selector ->
            val values = items.mapNotNull { item ->
                try {
                    extract(item, selector)
                } catch (_: Exception) {
                    null
                }
            }
            if (values.isEmpty()) return@mapNotNull null
            val hitWeight = if (dateBonus) 50 else 70
            val hitScore = values.size * hitWeight / items.size
            val semanticScore = semanticScore(field, selector)
            val parsedDates = if (dateBonus) values.count { DateParser.toEpochMillis(it) != null } else 0
            val parseScore = if (dateBonus) parsedDates * 30 / items.size else 0
            val diversityPenalty = titleDiversityPenalty(field, selector, values)
            Scored(
                selector,
                values,
                (hitScore + semanticScore + parseScore - diversityPenalty).coerceIn(0, 100),
                parsedDates,
            )
        }.sortedWith(
            compareByDescending<Scored> { it.score }
                .thenByDescending { it.values.size }
                .thenBy { it.selector.length }
                .thenBy { it.selector },
        )
        val best = scored.firstOrNull()
        val diagnostics = when {
            best == null -> listOf(ParserDiagnostic(ParserDiagnosticCode.FIELD_NO_CONSISTENT_CANDIDATE))
            dateBonus -> listOf(
                ParserDiagnostic(
                    ParserDiagnosticCode.FIELD_MATCH_COUNT,
                    listOf(ParserDiagnosticArgument.Count(best.values.size), ParserDiagnosticArgument.Count(items.size)),
                ),
                ParserDiagnostic(
                    ParserDiagnosticCode.FIELD_DATE_PARSE_COUNT,
                    listOf(ParserDiagnosticArgument.Count(best.parsedDates), ParserDiagnosticArgument.Count(items.size)),
                ),
            )
            else -> listOf(
                ParserDiagnostic(
                    ParserDiagnosticCode.FIELD_MATCH_COUNT,
                    listOf(ParserDiagnosticArgument.Count(best.values.size), ParserDiagnosticArgument.Count(items.size)),
                ),
                ParserDiagnostic(ParserDiagnosticCode.FIELD_SEMANTIC_PRIORITY),
            )
        }
        return FieldSuggestion(
            field = field,
            selector = best?.selector,
            hitCount = best?.values?.size ?: 0,
            sampleValues = best?.values?.take(SAMPLE_LIMIT).orEmpty(),
            confidence = best?.score ?: 0,
            diagnostics = diagnostics,
        )
    }

    /** Prefers titles that vary across items over repeated category labels or prefixes. */
    private fun titleDiversityPenalty(field: VisualField, selector: String, values: List<String>): Int {
        if (field != VisualField.TITLE || values.size < RepeatedBlockScanner.MIN_RECOMMENDED_ITEMS) return 0
        if (isStrongTitleSelector(selector)) return 0
        val uniqueCount = values.map { it.lowercase() }.distinct().size
        return (values.size - uniqueCount) * MAX_TITLE_DIVERSITY_PENALTY / values.size
    }

    /** Repeated text alone does not penalize links, headings, or explicit title and headline markup. */
    private fun isStrongTitleSelector(selector: String): Boolean {
        val low = selector.lowercase()
        if ("a[href]" in low) return true
        val tokens = low.split(Regex("[^a-z0-9]+"))
        return tokens.any { it == "title" || it == "headline" || it.matches(Regex("h[1-6]")) }
    }

    private const val MAX_TITLE_DIVERSITY_PENALTY = 30

    private fun semanticScore(field: VisualField, selector: String): Int {
        val low = selector.lowercase()
        val tokens = when (field) {
            VisualField.TITLE -> listOf("h1", "h2", "h3", "title", "headline", "subject")
            VisualField.LINK -> listOf("title", "headline", "subject")
            VisualField.IMAGE -> listOf("img", "thumb", "image", "photo")
            VisualField.CONTENT -> listOf("summary", "excerpt", "description", "content")
            VisualField.AUTHOR -> listOf("author", "byline", "writer", "creator", "nickname", "username", "nick")
            VisualField.DATE -> listOf("time", "date", "published", "updated")
        }
        val base = if (tokens.any { low.contains(it) }) 20 else 5
        return if (field == VisualField.TITLE && low.contains("> a")) base + 5 else base
    }

    private fun safeCssName(value: String): Boolean =
        value.matches(Regex("[A-Za-z_-][A-Za-z0-9_-]{0,80}")) && !looksGenerated(value)

    private fun looksGenerated(value: String): Boolean {
        if (value.length >= 30) return true
        val digits = value.count(Char::isDigit)
        return value.isNotEmpty() && digits.toDouble() / value.length >= 0.35
    }

    private fun emptyResult() = Result(
        mapping = VisualFieldMapping(),
        suggestions = VisualField.entries.map {
            FieldSuggestion(
                it,
                null,
                0,
                emptyList(),
                0,
                listOf(ParserDiagnostic(ParserDiagnosticCode.FIELD_NO_CONSISTENT_CANDIDATE)),
            )
        },
    )
}
