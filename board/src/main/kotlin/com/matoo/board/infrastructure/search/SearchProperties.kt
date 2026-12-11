package com.matoo.board.infrastructure.search

import org.springframework.boot.context.properties.ConfigurationProperties

/** Post search settings (APP__SEARCH__*), the same keys as the Rust board service. Off by default: search answers 503. */
@ConfigurationProperties(prefix = "search")
data class SearchProperties(
    val enabled: Boolean = false,
    /** `https://user:password@host:port`; a secret. */
    val url: String = "",
    /** The read alias; the write alias is `<index>-write`, the indexes `<index>-<n>`. */
    val index: String = "posts",
    val analyzer: Analyzer = Analyzer.NORI,
    val timeoutMs: Long = 3_000,
) {
    /** How Korean text is split into words. */
    enum class Analyzer {
        /** Korean morphological analysis (the analysis-nori plugin). */
        NORI,

        /** Unicode word boundaries (the analysis-icu plugin), for hosts without nori. Compromise: particles stay attached. */
        ICU,

        /** Built in everywhere: words plus overlapping two-character pieces of CJK text. Compromise: matches more loosely. */
        STANDARD,
    }

    override fun toString() = "SearchProperties(enabled=$enabled, url=***, index=$index, analyzer=$analyzer, timeoutMs=$timeoutMs)"
}
