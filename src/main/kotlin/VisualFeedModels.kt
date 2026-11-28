package htmlfeed

/** Confidence that a candidate represents a structured list. */
enum class CandidateConfidence { STABLE, NEEDS_REVIEW, FRAGILE }

enum class VisualField { TITLE, LINK, IMAGE, CONTENT, AUTHOR, DATE }

data class VisualFieldMapping(
    val title: String? = null,
    val link: String? = null,
    val image: String? = null,
    val content: String? = null,
    val author: String? = null,
    val date: String? = null,
) {
    /** Converts suggested selectors into a reusable extraction profile. */
    fun toDomSelectorProfile(itemSelector: String): DomSelectorProfile = DomSelectorProfile(
        itemSelector = itemSelector,
        titleSelector = title,
        linkSelector = link,
        imageSelector = image,
        contentSelector = content,
        authorSelector = author,
        dateSelector = date,
    )
}

data class VisualPreviewItem(
    val title: String? = null,
    val link: String? = null,
    val image: String? = null,
    val content: String? = null,
    val author: String? = null,
    val date: String? = null,
)

data class VisualBlockCandidate(
    /** A selector-based ID that is stable for the same input and intended for the current analysis. */
    val id: String,
    val itemSelector: String,
    val itemCount: Int,
    val score: Int,
    val confidence: CandidateConfidence,
    val samples: List<VisualPreviewItem>,
    val suggestedMapping: VisualFieldMapping,
    val titleHitCount: Int,
    val linkHitCount: Int,
    val diagnostics: List<ParserDiagnostic>,
) {
    val reasons: List<String> get() = diagnostics.map(ParserDiagnostic::englishMessage)
}

data class FieldSuggestion(
    val field: VisualField,
    val selector: String?,
    val hitCount: Int,
    val sampleValues: List<String>,
    val confidence: Int,
    val diagnostics: List<ParserDiagnostic>,
) {
    val reasons: List<String> get() = diagnostics.map(ParserDiagnostic::englishMessage)
}
