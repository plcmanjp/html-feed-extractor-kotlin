package htmlfeed

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Extracts entries from static HTML using a [DomSelectorProfile].
 * Each entry requires a title and link. Invalid entries produce diagnostics.
 */
object HtmlDomParser {

    /**
     * Preview fields preserve missing titles and links before extraction skips those entries.
     */
    data class RawPreviewItem(
        val title: String? = null,
        val link: String? = null,
        val image: String? = null,
        val content: String? = null,
        val author: String? = null,
        val dateText: String? = null,
    )

    /** A preview either returns a list of raw items or fails to evaluate the input. */
    sealed interface PreviewOutcome {
        data class Success(val items: List<RawPreviewItem>) : PreviewOutcome
        data class Failure(val kind: FailureKind, val diagnostic: ParserDiagnostic) : PreviewOutcome {
            val reason: String get() = diagnostic.englishMessage()
        }
    }

    /**
     * Applies the same selectors as [parse] and returns raw preview items.
     * The preview includes items with missing titles or links and retains duplicates.
     */
    fun preview(html: String?, base: String?, profile: DomSelectorProfile): PreviewOutcome {
        if (html.isNullOrEmpty()) {
            return PreviewOutcome.Failure(FailureKind.EMPTY_INPUT, ParserDiagnostic(ParserDiagnosticCode.EMPTY_INPUT))
        }

        val doc = try {
            if (base != null) Jsoup.parse(html, base) else Jsoup.parse(html)
        } catch (_: Exception) {
            return PreviewOutcome.Failure(
                FailureKind.MALFORMED,
                ParserDiagnostic(ParserDiagnosticCode.HTML_PARSE_FAILED),
            )
        }

        val items = try {
            doc.select(profile.itemSelector)
        } catch (_: Exception) {
            return PreviewOutcome.Failure(
                FailureKind.UNSUPPORTED,
                ParserDiagnostic(ParserDiagnosticCode.ITEM_SELECTOR_INVALID),
            )
        }

        val raws = ArrayList<RawPreviewItem>()
        for (item in items) {
            try {
                raws.add(buildRawItem(item, base, profile))
            } catch (_: Exception) {
                // Include failed items with null fields so the preview reflects missing values.
                raws.add(RawPreviewItem())
            }
        }
        return PreviewOutcome.Success(raws)
    }

    /** Applies the same extraction rules as [buildEntry] and keeps missing fields as null. */
    private fun buildRawItem(
        item: Element,
        base: String?,
        profile: DomSelectorProfile,
    ): RawPreviewItem {
        val linkEl = profile.linkSelector?.let { item.selectFirst(it) } ?: item.selectFirst("a[href]")
        val rawLink = when {
            linkEl == null -> null
            profile.linkAttr.isNotBlank() && linkEl.hasAttr(profile.linkAttr) ->
                linkEl.absUrl(profile.linkAttr).ifBlank { linkEl.attr(profile.linkAttr) }
            else -> linkEl.absUrl("href").ifBlank { linkEl.attr("href") }
        }
        val link = UrlResolver.resolveLink(base, rawLink)

        val rawTitle = if (profile.titleSelector == null) {
            item.text()
        } else {
            item.selectFirst(profile.titleSelector)?.text()
        }
        val title = rawTitle?.let { TextSanitizer.cleanText(it) }?.takeIf { it.isNotBlank() }

        val content = profile.contentSelector?.let { item.selectFirst(it)?.text() }
            ?.let { TextSanitizer.cleanText(it) }?.takeIf { it.isNotBlank() }

        val image = profile.imageSelector?.let { sel ->
            extractImage(item, sel, base, profile)
        }

        val author = profile.authorSelector?.let { item.selectFirst(it)?.text() }
            ?.let { TextSanitizer.cleanText(it) }?.takeIf { it.isNotBlank() }

        val dateText = profile.dateSelector?.let { sel ->
            val dateEl = item.selectFirst(sel) ?: return@let null
            HtmlElementPolicy.selectDateSource(dateEl).raw
        }

        return RawPreviewItem(
            title = title,
            link = link,
            image = image,
            content = content,
            author = author,
            dateText = dateText,
        )
    }

    fun parse(html: String?, base: String?, profile: DomSelectorProfile): ParseResult {
        if (html.isNullOrEmpty()) {
            val diagnostic = ParserDiagnostic(ParserDiagnosticCode.EMPTY_INPUT)
            return ParseResult.Failure(FailureKind.EMPTY_INPUT, diagnostic.englishMessage(), diagnostic)
        }

        val doc = try {
            if (base != null) Jsoup.parse(html, base) else Jsoup.parse(html)
        } catch (_: Exception) {
            val diagnostic = ParserDiagnostic(ParserDiagnosticCode.HTML_PARSE_FAILED)
            return ParseResult.Failure(FailureKind.MALFORMED, diagnostic.englishMessage(), diagnostic)
        }

        val items = try {
            doc.select(profile.itemSelector)
        } catch (_: Exception) {
            val diagnostic = ParserDiagnostic(ParserDiagnosticCode.ITEM_SELECTOR_INVALID)
            return ParseResult.Failure(FailureKind.UNSUPPORTED, diagnostic.englishMessage(), diagnostic)
        }

        val entries = ArrayList<FeedEntry>()
        val diagnostics = ArrayList<ParserDiagnostic>()
        val seen = HashSet<String>()

        for (item in items) {
            try {
                val entry = buildEntry(item, base, profile, diagnostics) ?: continue
                // Keep only the first entry with each link.
                if (seen.add(entry.link)) {
                    entries.add(entry)
                } else {
                    diagnostics.add(
                        ParserDiagnostic(
                            ParserDiagnosticCode.DUPLICATE_LINK,
                            listOf(ParserDiagnosticArgument.ExternalText(entry.link)),
                        ),
                    )
                }
            } catch (_: Exception) {
                diagnostics.add(ParserDiagnostic(ParserDiagnosticCode.ITEM_PARSE_FAILED))
            }
        }
        return ParseResult.Success(
            entries = entries,
            warnings = diagnostics.map(ParserDiagnostic::englishMessage),
            diagnostics = diagnostics,
        )
    }

    private fun buildEntry(
        item: Element,
        base: String?,
        profile: DomSelectorProfile,
        diagnostics: MutableList<ParserDiagnostic>,
    ): FeedEntry? {
        // Use the first a[href] if linkSelector does not select an element.
        val linkEl = profile.linkSelector?.let { item.selectFirst(it) } ?: item.selectFirst("a[href]")
        val rawLink = when {
            linkEl == null -> null
            profile.linkAttr.isNotBlank() && linkEl.hasAttr(profile.linkAttr) ->
                linkEl.absUrl(profile.linkAttr).ifBlank { linkEl.attr(profile.linkAttr) }
            else -> linkEl.absUrl("href").ifBlank { linkEl.attr("href") }
        }
        val link = UrlResolver.resolveLink(base, rawLink)
        if (link == null) {
            diagnostics.add(ParserDiagnostic(ParserDiagnosticCode.LINK_MISSING_OR_DISALLOWED))
            return null
        }

        // Use the item's text when no title selector is configured.
        val rawTitle = if (profile.titleSelector == null) {
            item.text()
        } else {
            item.selectFirst(profile.titleSelector)?.text()
        }
        val title = rawTitle?.let { TextSanitizer.cleanText(it) }?.takeIf { it.isNotBlank() }
        if (title == null) {
            diagnostics.add(
                ParserDiagnostic(
                    ParserDiagnosticCode.TITLE_MISSING,
                    listOf(ParserDiagnosticArgument.ExternalText(link)),
                ),
            )
            return null
        }

        val summary = profile.contentSelector?.let { item.selectFirst(it)?.text() }
            ?.let { TextSanitizer.cleanText(it) }?.takeIf { it.isNotBlank() }

        val image = profile.imageSelector?.let { sel ->
            extractImage(item, sel, base, profile)
        }

        val author = profile.authorSelector?.let { item.selectFirst(it)?.text() }
            ?.let { TextSanitizer.cleanText(it) }?.takeIf { it.isNotBlank() }

        val dateMillis = profile.dateSelector?.let { sel ->
            val dateEl = item.selectFirst(sel) ?: return@let null
            val source = HtmlElementPolicy.selectDateSource(dateEl)
            if (source.epochMillis == null && !source.rejectedRaw.isNullOrBlank()) {
                diagnostics.add(
                    ParserDiagnostic(
                        ParserDiagnosticCode.DATE_PARSE_FAILED,
                        listOf(ParserDiagnosticArgument.ExternalText(source.rejectedRaw)),
                    ),
                )
            }
            source.epochMillis
        }

        return FeedEntry.of(
            title = title,
            link = link,
            rawId = link,
            summary = summary,
            imageUrl = image,
            author = author,
            publishedAtEpochMillis = dateMillis,
        )
    }

    /** Tries image attributes in order for lazy-loaded images and resolves the URL. */
    private fun extractImage(
        item: Element,
        selector: String,
        base: String?,
        profile: DomSelectorProfile,
    ): String? {
        for (element in item.select(selector)) {
            if (HtmlElementPolicy.isDecorativeProfileImage(element, item)) continue
            for (attr in profile.imageAttrs) {
                if (element.hasAttr(attr)) {
                    val abs = element.absUrl(attr).ifBlank { element.attr(attr) }
                    val resolved = UrlResolver.resolveImage(base, abs, httpGuard = true)
                    if (resolved != null) return resolved
                }
            }
        }
        return null
    }
}
