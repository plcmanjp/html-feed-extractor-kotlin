# HTML Feed Extractor for Kotlin

[한국어 문서](README.ko.md)

A Kotlin/JVM library that finds repeated lists in static HTML and suggests CSS selectors for extracting fields such as titles and links.

- `RepeatedBlockScanner` ranks repeated lists and returns a preview of each candidate.
- `TextNodeSearch` finds the path to a node that contains a phrase. Pass that path to `SelectorCandidateBuilder` to get CSS selector candidates and match counts.
- `FieldSuggestionBuilder` suggests selectors for titles, links, images, summaries, authors, and dates.
- `HtmlDomParser` extracts entries using a selected profile and reports why it skipped individual entries.

If you used the earlier `io.github.plcmanjp.htmlfeed` package, update your imports to `htmlfeed`.

## Example

The base URL resolves relative links in the HTML. This example uses a synthetic fixture from the repository.

```kotlin
import htmlfeed.HtmlDomParser
import htmlfeed.ParseResult
import htmlfeed.RepeatedBlockScanner
import java.nio.file.Files
import java.nio.file.Path

val html = Files.readString(Path.of("src/test/resources/html/lab-updates.html"))
val base = "https://lab.example/updates/"
val scan = RepeatedBlockScanner.scan(html, base)
val candidate = when (scan) {
    is RepeatedBlockScanner.Outcome.Success -> scan.candidates.firstOrNull()
    is RepeatedBlockScanner.Outcome.Failure -> error(scan.reason)
} ?: error("No repeated list found")

val profile = candidate.suggestedMapping.toDomSelectorProfile(candidate.itemSelector)
when (val result = HtmlDomParser.parse(html, base, profile)) {
    is ParseResult.Success -> result.entries.forEach { println(it.title + " " + it.link) }
    is ParseResult.Failure -> error(result.reason)
}
```

## Build and test

Run the Gradle Wrapper with JDK 17. On Windows, use PowerShell.

```powershell
.\gradlew.bat build
```

On macOS and Linux, run `./gradlew build`. To verify the artifacts from scratch, run `clean build` in a fresh checkout. All test fixtures use synthetic HTML.

## Input and output

The library takes an HTML string and an optional base URL. The caller handles HTTP fetching and JavaScript rendering. Use CSS selectors from a configuration you control, and apply your application's policy before displaying extracted text or requesting extracted URLs.

## Origin and license

The library is based on FeedGrove's HTML analysis and extraction code. It is available under the [Apache License 2.0](LICENSE). See the [third-party notices](THIRD_PARTY_NOTICES.md) for dependency licenses.
