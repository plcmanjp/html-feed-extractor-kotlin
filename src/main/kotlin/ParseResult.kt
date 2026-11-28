package htmlfeed

/** Describes why extraction could not produce a result. */
enum class FailureKind {
    /** The input is empty. */
    EMPTY_INPUT,

    /** The HTML could not be parsed. */
    MALFORMED,

    /** The input format or selector profile is unsupported. */
    UNSUPPORTED,
}

/** A successful extraction may contain zero entries. Item warnings remain available as typed diagnostics. */
sealed interface ParseResult {
    data class Success(
        val entries: List<FeedEntry>,
        val warnings: List<String> = emptyList(),
        val diagnostics: List<ParserDiagnostic> = emptyList(),
    ) : ParseResult

    data class Failure(
        val kind: FailureKind,
        val reason: String,
        val diagnostic: ParserDiagnostic? = null,
    ) : ParseResult
}

/** Diagnostic codes for HTML analysis and extraction. */
enum class ParserDiagnosticCode {
    EMPTY_INPUT,
    HTML_PARSE_FAILED,
    ITEM_SELECTOR_INVALID,
    DUPLICATE_LINK,
    ITEM_PARSE_FAILED,
    LINK_MISSING_OR_DISALLOWED,
    TITLE_MISSING,
    DATE_PARSE_FAILED,
    FIELD_NO_CONSISTENT_CANDIDATE,
    FIELD_MATCH_COUNT,
    FIELD_DATE_PARSE_COUNT,
    FIELD_SEMANTIC_PRIORITY,
    SIMILAR_BLOCK_COUNT,
    TITLE_LINK_HIT_COUNT,
    MEANINGFUL_STRUCTURE,
    MENU_PROXIMITY_REVIEW,
    SELECTOR_STABLE_ID,
    SELECTOR_AUTO_CLASS,
    SELECTOR_SEMANTIC_CLASS,
    SELECTOR_DATA_ATTRIBUTE,
    SELECTOR_TAG_ONLY,
    SELECTOR_NTH_CHILD,
    SELECTOR_MATCH_ZERO,
    SELECTOR_MATCH_BELOW_MINIMUM,
    SELECTOR_MATCH_COUNT,
}

/** Typed diagnostic arguments. [ExternalText] preserves text from the input as supplied. */
sealed interface ParserDiagnosticArgument {
    data class Count(val value: Int) : ParserDiagnosticArgument
    data class ExternalText(val value: String) : ParserDiagnosticArgument
}

data class ParserDiagnostic(
    val code: ParserDiagnosticCode,
    val arguments: List<ParserDiagnosticArgument> = emptyList(),
) {
    fun count(index: Int): Int = (arguments[index] as ParserDiagnosticArgument.Count).value
    fun externalText(index: Int): String = (arguments[index] as ParserDiagnosticArgument.ExternalText).value

    /** Returns a short English message with bounded snippets of external text. */
    fun englishMessage(externalLimit: Int = 60): String {
        fun external(index: Int) = externalText(index).take(externalLimit)
        return when (code) {
            ParserDiagnosticCode.EMPTY_INPUT -> "Input is empty"
            ParserDiagnosticCode.HTML_PARSE_FAILED -> "Unable to parse HTML"
            ParserDiagnosticCode.ITEM_SELECTOR_INVALID -> "Item selector is invalid"
            ParserDiagnosticCode.DUPLICATE_LINK -> "Skipped duplicate link: ${external(0)}"
            ParserDiagnosticCode.ITEM_PARSE_FAILED -> "Skipped an item that could not be parsed"
            ParserDiagnosticCode.LINK_MISSING_OR_DISALLOWED -> "Skipped item with a missing or disallowed link"
            ParserDiagnosticCode.TITLE_MISSING -> "Skipped item with no title: ${external(0)}"
            ParserDiagnosticCode.DATE_PARSE_FAILED -> "Kept item but could not parse date: ${external(0)}"
            ParserDiagnosticCode.FIELD_NO_CONSISTENT_CANDIDATE -> "No consistent candidate found"
            ParserDiagnosticCode.FIELD_MATCH_COUNT -> "Matched ${count(0)} of ${count(1)} items"
            ParserDiagnosticCode.FIELD_DATE_PARSE_COUNT -> "Parsed ${count(0)} of ${count(1)} dates"
            ParserDiagnosticCode.FIELD_SEMANTIC_PRIORITY -> "Preferred semantic tags and attributes"
            ParserDiagnosticCode.SIMILAR_BLOCK_COUNT -> "Found ${count(0)} similar post blocks"
            ParserDiagnosticCode.TITLE_LINK_HIT_COUNT -> "Titles ${count(0)}/${count(1)}, links ${count(2)}/${count(1)}"
            ParserDiagnosticCode.MEANINGFUL_STRUCTURE -> "Uses meaningful structural attributes"
            ParserDiagnosticCode.MENU_PROXIMITY_REVIEW -> "Close to a menu area; review recommended"
            ParserDiagnosticCode.SELECTOR_STABLE_ID -> "Stable id attribute"
            ParserDiagnosticCode.SELECTOR_AUTO_CLASS -> "Generated class with a high hash or digit ratio"
            ParserDiagnosticCode.SELECTOR_SEMANTIC_CLASS -> "Meaningful class"
            ParserDiagnosticCode.SELECTOR_DATA_ATTRIBUTE -> "data-* attribute"
            ParserDiagnosticCode.SELECTOR_TAG_ONLY -> "Tag only; broad match risk"
            ParserDiagnosticCode.SELECTOR_NTH_CHILD -> "Position-dependent nth-child; fragile when markup changes"
            ParserDiagnosticCode.SELECTOR_MATCH_ZERO -> "Matched no items"
            ParserDiagnosticCode.SELECTOR_MATCH_BELOW_MINIMUM -> "Matched ${count(0)} items; fewer than 3"
            ParserDiagnosticCode.SELECTOR_MATCH_COUNT -> "Matched ${count(0)} items"
        }
    }
}
