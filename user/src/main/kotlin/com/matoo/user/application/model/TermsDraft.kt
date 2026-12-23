package com.matoo.user.application.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus
import com.matoo.core.util.CoreUtil
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.terms.Terms
import com.matoo.user.domain.model.terms.TermsKind
import java.time.Instant
import java.time.temporal.ChronoUnit

/** A terms version as administrators see it. */
data class PublishedTerms(
    val terms: Terms,
    val createdAt: Instant,
    /** The languages it is translated into. */
    val translations: List<SupportedLocale> = emptyList(),
)

/** A translation of a terms version. */
data class TermsTranslation(
    val termsId: String,
    val locale: SupportedLocale,
    val title: String,
    val content: String,
    val createdAt: Instant,
)

/** What an administrator enters for a translation. */
data class TranslationDraft(
    val locale: String,
    val title: String,
    val content: String,
) {
    /** The translation to store, or 400; the original is in the default language, so that one is refused. */
    fun check(
        termsId: String,
        now: Instant,
    ): TermsTranslation {
        val language = supportedLocale(locale)
        requireStatus(language != SupportedLocale.DEFAULT, ErrorCode.BAD_REQUEST) { "the original text is already in ${language.tag}" }
        return TermsTranslation(
            termsId = termsId,
            locale = language,
            title = text("title", title, TermsDraft.MAX_TITLE),
            content = text("content", content, TermsDraft.MAX_CONTENT),
            createdAt = now.truncatedTo(ChronoUnit.SECONDS),
        )
    }
}

/** What an administrator enters for a new version; [effectiveAt] null means now. */
data class TermsDraft(
    val kind: String,
    val version: String,
    val title: String,
    val content: String,
    val contentUrl: String?,
    val required: Boolean,
    val effectiveAt: Instant?,
) {
    /** The version to store, or 400. Whole seconds count, so it can take effect in the current one. */
    fun check(now: Instant): PublishedTerms {
        val createdAt = now.truncatedTo(ChronoUnit.SECONDS)
        val from = effectiveAt?.truncatedTo(ChronoUnit.SECONDS) ?: createdAt
        requireStatus(from >= createdAt, ErrorCode.BAD_REQUEST) { "effectiveAt must not be in the past" }
        requireStatus(from < LATEST, ErrorCode.BAD_REQUEST) { "effectiveAt must be before 2038" }
        val url = contentUrl?.ifEmpty { null }
        requireStatus(url == null || isHttps(url), ErrorCode.BAD_REQUEST) {
            "contentUrl must be an https address of at most $MAX_URL characters"
        }
        val terms =
            Terms(
                id = CoreUtil.generateId(),
                kind = termsKind(kind),
                version = text("version", version, MAX_VERSION),
                title = text("title", title, MAX_TITLE),
                content = text("content", content, MAX_CONTENT),
                contentUrl = url,
                required = required,
                effectiveAt = from,
            )
        return PublishedTerms(terms, createdAt)
    }

    companion object {
        const val MAX_VERSION = 20
        const val MAX_TITLE = 200
        const val MAX_CONTENT = 50_000
        const val MAX_URL = 500

        /** MySQL's TIMESTAMP, in the Rust services, ends later that month. */
        private val LATEST = Instant.parse("2038-01-01T00:00:00Z")

        // Not java.net.URI, which refuses an internationalized host.
        private val HTTPS = Regex("https://[^\\s/?#@\\\\:][^\\s/?#@\\\\]*([/?#]\\S*)?", RegexOption.IGNORE_CASE)

        // It becomes a link on a public page, so javascript: and the like are refused.
        private fun isHttps(url: String): Boolean = url.length() <= MAX_URL && HTTPS.matches(url)
    }
}

private fun text(
    name: String,
    raw: String,
    max: Int,
): String {
    val value = raw.trim()
    requireStatus(value.length() in 1..max, ErrorCode.BAD_REQUEST) { "$name must be 1 to $max characters" }
    return value
}

private fun String.length(): Int = codePointCount(0, length)

/** The kind named [name], or 400. */
fun termsKind(name: String): TermsKind =
    TermsKind.entries.firstOrNull { it.name == name }
        ?: throw DomainException(ErrorCode.BAD_REQUEST, "unknown terms kind \"$name\"")
