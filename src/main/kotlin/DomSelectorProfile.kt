package htmlfeed

/** CSS selectors for identifying repeated items and extracting fields from each item. */
data class DomSelectorProfile(
    /** Selects the containers for repeated items. */
    val itemSelector: String,
    /** Selects the title within each item. If null, uses the item's text. */
    val titleSelector: String? = null,
    /** Selects the link within each item, falling back to the first `a[href]`. */
    val linkSelector: String? = null,
    val contentSelector: String? = null,
    val imageSelector: String? = null,
    val authorSelector: String? = null,
    val dateSelector: String? = null,
    /** Attribute to read from the link element. Defaults to `href`. */
    val linkAttr: String = "href",
    /** Ordered image attributes to try. Lazy-loaded `data-src` comes before placeholder `src`. */
    val imageAttrs: List<String> = listOf("data-src", "data-original", "src"),
) {
    init {
        require(itemSelector.isNotBlank()) { "itemSelector must not be blank" }
    }
}
