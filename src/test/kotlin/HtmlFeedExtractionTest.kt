package htmlfeed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HtmlFeedExtractionTest {
    private val base = "https://lab.example/updates/"
    private val source = checkNotNull(javaClass.getResource("/html/lab-updates.html")).readText()
    private val profile = DomSelectorProfile(
        itemSelector = "article.update",
        titleSelector = "h2 a",
        linkSelector = "h2 a",
        imageSelector = "img",
    )

    @Test
    fun `repeated list analysis is deterministic and excludes menu links and advertisements`() {
        val first = assertIs<RepeatedBlockScanner.Outcome.Success>(RepeatedBlockScanner.scan(source, base))
        assertEquals(first, RepeatedBlockScanner.scan(source, base))

        val candidate = first.candidates.first()
        assertEquals(3, candidate.itemCount)
        assertEquals(
            listOf("Pressure sensor setup", "Temperature logging", "Inspection notes"),
            candidate.samples.map { it.title },
        )
        assertEquals("https://lab.example/updates/pressure-sensor", candidate.samples.first().link)
    }

    @Test
    fun `title search provides a path for stable selector suggestions`() {
        val match = TextNodeSearch.search(source, "Pressure sensor setup").single()
        val suggestions = SelectorCandidateBuilder.build(source, match.nodePath)
        assertEquals(suggestions, SelectorCandidateBuilder.build(source, match.nodePath))
        assertEquals(3, suggestions.first().matchCount)
        assertEquals(SelectorCandidateBuilder.Basis.STABLE_CLASS, suggestions.first().basis)
    }

    @Test
    fun `suggested field mapping can extract the same list repeatedly`() {
        val candidate = assertIs<RepeatedBlockScanner.Outcome.Success>(RepeatedBlockScanner.scan(source, base))
            .candidates.first()
        val mapping = FieldSuggestionBuilder.build(source, base, candidate.itemSelector).mapping
        assertNotNull(mapping.title)
        assertNotNull(mapping.link)
        val suggested = mapping.toDomSelectorProfile(candidate.itemSelector)

        val extracted = assertIs<ParseResult.Success>(HtmlDomParser.parse(source, base, suggested))
        assertEquals(extracted, HtmlDomParser.parse(source, base, suggested))
        assertEquals(candidate.samples.map { it.title }, extracted.entries.map { it.title })
        assertEquals(candidate.samples.map { it.link }, extracted.entries.map { it.link })
    }

    @Test
    fun `duplicate links and entries missing required fields produce typed diagnostics`() {
        val html = """
            <article class="update">
              <h2><a href="details/1">Pressure &amp; flow</a></h2>
              <img src="/placeholder.png" data-src="/photos/sensor.png" alt="">
            </article>
            <article class="update"><h2><a href="details/1">Duplicate</a></h2></article>
            <article class="update"><h2><a>Link unavailable</a></h2></article>
            <article class="update"><h2><a href="details/2"></a></h2></article>
        """.trimIndent()
        val result = assertIs<ParseResult.Success>(HtmlDomParser.parse(html, base, profile))
        val item = result.entries.single()

        assertEquals("Pressure & flow", item.title)
        assertEquals("https://lab.example/updates/details/1", item.link)
        assertEquals("https://lab.example/photos/sensor.png", item.imageUrl)
        val codes = result.diagnostics.map { it.code }
        assertTrue(ParserDiagnosticCode.DUPLICATE_LINK in codes)
        assertTrue(ParserDiagnosticCode.LINK_MISSING_OR_DISALLOWED in codes)
        assertTrue(ParserDiagnosticCode.TITLE_MISSING in codes)
    }

    @Test
    fun `empty results are distinguished from empty input and invalid selectors`() {
        val noMatch = assertIs<ParseResult.Success>(HtmlDomParser.parse("<p>No updates</p>", base, profile))
        val emptyInput = assertIs<ParseResult.Failure>(HtmlDomParser.parse("", base, profile))
        val invalidSelector = assertIs<ParseResult.Failure>(
            HtmlDomParser.parse(source, base, profile.copy(itemSelector = "article[")),
        )

        assertTrue(noMatch.entries.isEmpty())
        assertEquals(FailureKind.EMPTY_INPUT, emptyInput.kind)
        assertEquals(ParserDiagnosticCode.ITEM_SELECTOR_INVALID, invalidSelector.diagnostic?.code)
    }

    @Test
    fun `list analysis rejects input beyond its documented size limit`() {
        val result = RepeatedBlockScanner.scan(" ".repeat(RepeatedBlockScanner.MAX_HTML_CHARS + 1))
        assertEquals(RepeatedBlockScanner.Outcome.Failure(RepeatedBlockScanner.Reason.INPUT_TOO_LARGE), result)
    }
}
