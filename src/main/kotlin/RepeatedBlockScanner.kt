package htmlfeed

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Finds and ranks repeated item lists in a static HTML document. */
object RepeatedBlockScanner {
    const val MAX_HTML_CHARS = 5_000_000
    const val MAX_DOM_NODES = 50_000
    const val MAX_SIBLING_SIGNATURES = 10_000
    const val MAX_CANDIDATES = 5
    const val SAMPLE_LIMIT = 3
    const val MIN_RECOMMENDED_ITEMS = 3

    sealed interface Outcome {
        data class Success(
            val candidates: List<VisualBlockCandidate>,
            val nodeLimitReached: Boolean,
        ) : Outcome

        data class Failure(val reason: Reason) : Outcome
    }

    enum class Reason { EMPTY_INPUT, INPUT_TOO_LARGE, TOO_COMPLEX, MALFORMED }

    private data class RawCandidate(val selector: String, val elements: List<Element>, val structuralScore: Int)

    fun scan(html: String, base: String? = null): Outcome {
        if (html.isEmpty()) return Outcome.Failure(Reason.EMPTY_INPUT)
        if (html.length > MAX_HTML_CHARS) return Outcome.Failure(Reason.INPUT_TOO_LARGE)
        val document = try {
            if (base == null) Jsoup.parse(html) else Jsoup.parse(html, base)
        } catch (_: Exception) {
            return Outcome.Failure(Reason.MALFORMED)
        }
        val all = document.getAllElements()
        val nodeLimitReached = all.size > MAX_DOM_NODES
        if (nodeLimitReached) return Outcome.Failure(Reason.TOO_COMPLEX)
        val parents = all.take(MAX_DOM_NODES).filter { it.childrenSize() >= MIN_RECOMMENDED_ITEMS }
        val raw = linkedMapOf<String, RawCandidate>()
        var signatureCount = 0
        for (parent in parents) {
            if (isExcludedRegion(parent)) continue
            val children = parent.children()
            val commonChildClasses = commonRepeatedItemClasses(children)
            val excludedChildren = children.filter { isExcludedRepeatedItem(it, commonChildClasses) }.toSet()
            val excludedClasses = excludedChildren
                .flatMap { it.classNames() }
                .filter(::safeCssName)
                .distinct()
                .sorted()
            val groups = linkedMapOf<String, MutableList<Element>>()
            for (child in children) {
                if (isExcludedRegion(child) || child in excludedChildren) continue
                groups.getOrPut("tag:${child.tagName()}") { mutableListOf() }.add(child)
                child.classNames().filter(::safeCssName).sorted().forEach { cls ->
                    groups.getOrPut("class:${child.tagName()}.$cls") { mutableListOf() }.add(child)
                }
                child.attributes().asList()
                    .map { it.key.lowercase() }
                    .filter { it.startsWith("data-") && safeCssName(it) }
                    .sorted()
                    .forEach { key ->
                        groups.getOrPut("data:${child.tagName()}[$key]") { mutableListOf() }.add(child)
                    }
            }
            signatureCount += groups.size
            if (signatureCount > MAX_SIBLING_SIGNATURES) return Outcome.Failure(Reason.TOO_COMPLEX)
            for ((key, elements) in groups) {
                if (elements.size < MIN_RECOMMENDED_ITEMS || !looksLikePosts(elements)) continue
                val childSelector = key.substringAfter(':')
                val selector = scopedSelector(parent, childSelector, excludedClasses, document)
                val selected = try { document.select(selector) } catch (_: Exception) { continue }
                if (selected.size < MIN_RECOMMENDED_ITEMS) continue
                val score = structuralScore(parent, selected, childSelector)
                val candidate = RawCandidate(selector, selected, score)
                val previous = raw[selector]
                if (previous == null || candidate.structuralScore > previous.structuralScore) raw[selector] = candidate
            }
        }
        val built = raw.values.map { buildCandidate(html, base, it) }
            .filter { it.titleHitCount > 0 && it.linkHitCount > 0 }
            .sortedWith(compareByDescending<VisualBlockCandidate> { it.score }.thenBy { it.itemSelector })
            .distinctBy { candidate ->
                candidate.itemCount to candidate.samples.map { it.title to it.link }
            }
            .take(MAX_CANDIDATES)
        return Outcome.Success(built, nodeLimitReached = false)
    }

    private fun buildCandidate(html: String, base: String?, raw: RawCandidate): VisualBlockCandidate {
        val fields = FieldSuggestionBuilder.build(html, base, raw.selector)
        val profile = fields.mapping.toDomSelectorProfile(raw.selector)
        val previews = when (val result = HtmlDomParser.preview(html, base, profile)) {
            is HtmlDomParser.PreviewOutcome.Success -> result.items
            is HtmlDomParser.PreviewOutcome.Failure -> emptyList()
        }
        val titleHits = previews.count { !it.title.isNullOrBlank() }
        val linkHits = previews.count { !it.link.isNullOrBlank() }
        val completeness = if (previews.isEmpty()) 0 else (titleHits + linkHits) * 20 / (previews.size * 2)
        val score = (raw.structuralScore + completeness).coerceIn(0, 100)
        val confidence = when {
            score >= 75 && titleHits == previews.size && linkHits == previews.size -> CandidateConfidence.STABLE
            score >= 50 -> CandidateConfidence.NEEDS_REVIEW
            else -> CandidateConfidence.FRAGILE
        }
        val diagnostics = buildList {
            add(ParserDiagnostic(ParserDiagnosticCode.SIMILAR_BLOCK_COUNT, listOf(ParserDiagnosticArgument.Count(previews.size))))
            add(
                ParserDiagnostic(
                    ParserDiagnosticCode.TITLE_LINK_HIT_COUNT,
                    listOf(
                        ParserDiagnosticArgument.Count(titleHits),
                        ParserDiagnosticArgument.Count(previews.size),
                        ParserDiagnosticArgument.Count(linkHits),
                    ),
                ),
            )
            if (raw.selector.contains("#") || raw.selector.contains(".")) {
                add(ParserDiagnostic(ParserDiagnosticCode.MEANINGFUL_STRUCTURE))
            }
            if (raw.selector.contains(Regex("nav|header|footer", RegexOption.IGNORE_CASE))) {
                add(ParserDiagnostic(ParserDiagnosticCode.MENU_PROXIMITY_REVIEW))
            }
        }
        return VisualBlockCandidate(
            id = raw.selector,
            itemSelector = raw.selector,
            itemCount = previews.size,
            score = score,
            confidence = confidence,
            samples = previews.take(SAMPLE_LIMIT).map {
                VisualPreviewItem(it.title, it.link, it.image, it.content, it.author, it.dateText)
            },
            suggestedMapping = fields.mapping,
            titleHitCount = titleHits,
            linkHitCount = linkHits,
            diagnostics = diagnostics,
        )
    }

    private fun looksLikePosts(elements: List<Element>): Boolean {
        val meaningful = elements.count { element ->
            val text = TextSanitizer.cleanText(element.text())
            text.length >= 4 && element.selectFirst("a[href]") != null
        }
        return meaningful >= MIN_RECOMMENDED_ITEMS
    }

    private fun structuralScore(parent: Element, elements: List<Element>, childSelector: String): Int {
        var score = 35
        if (childSelector.contains('.') || childSelector.contains("[data-")) score += 15
        if (parent.id().isNotBlank() || parent.classNames().any(::safeCssName)) score += 10
        if (elements.first().tagName() in listOf("article", "li")) score += 10
        if (elements.size >= 5) score += 5
        val destinations = elements.mapNotNull { it.selectFirst("a[href]")?.attr("href") }.filter(String::isNotBlank)
        if (destinations.isNotEmpty() && destinations.distinct().size * 2 <= destinations.size) score -= 20
        val averageText = elements.sumOf { TextSanitizer.cleanText(it.text()).length } / elements.size
        if (averageText < 16) score -= 15
        val linkDensity = elements.sumOf { it.select("a[href]").size }.toDouble() / elements.size
        if (linkDensity > 5.0) score -= 15
        if (isExcludedRegion(parent)) score -= 40
        return score.coerceIn(0, 80)
    }

    private fun scopedSelector(
        parent: Element,
        childSelector: String,
        excludedClasses: List<String>,
        document: Document,
    ): String {
        val parentSelector = when {
            safeCssName(parent.id()) -> "#${parent.id()}"
            else -> parent.classNames().filter(::safeCssName).sorted().firstOrNull()?.let { "${parent.tagName()}.$it" }
        }
        val refinedChildSelector = childSelector + excludedClasses.joinToString("") { ":not(.$it)" }
        val scoped = parentSelector?.let { "$it > $refinedChildSelector" }
        if (scoped != null && try { document.select(scoped).isNotEmpty() } catch (_: Exception) { false }) return scoped
        return refinedChildSelector
    }

    private fun commonRepeatedItemClasses(elements: List<Element>): Set<String> = elements
        .flatMap { it.classNames() }
        .groupingBy { it }
        .eachCount()
        .filterValues { it >= MIN_RECOMMENDED_ITEMS }
        .keys

    private fun isExcludedRepeatedItem(element: Element, commonSiblingClasses: Set<String>): Boolean {
        val hasAdMeaning = element.classNames().any { className ->
            className.lowercase().split(Regex("[^a-z0-9]+"))
                .any { it in AD_ITEM_CLASS_TOKENS }
        }
        if (!hasAdMeaning) return false
        return element.classNames().none { it in commonSiblingClasses }
    }

    private fun isExcludedRegion(element: Element): Boolean {
        var current: Element? = element
        while (current != null) {
            if (current.tagName() in setOf("nav", "header", "footer")) return true
            val role = current.attr("role").lowercase()
            if (role in setOf("navigation", "menu", "banner", "contentinfo")) return true
            current = current.parent()
        }
        return false
    }

    private fun safeCssName(value: String): Boolean =
        value.matches(Regex("[A-Za-z_-][A-Za-z0-9_-]{0,80}")) &&
            value.length < 30 &&
            !looksGenerated(value)

    private fun looksGenerated(value: String): Boolean {
        val digits = value.count(Char::isDigit)
        return value.isNotEmpty() && digits.toDouble() / value.length >= 0.35
    }

    private val AD_ITEM_CLASS_TOKENS = setOf("ad", "ads", "adv", "advert", "advertisement", "sponsored", "promo")
}
