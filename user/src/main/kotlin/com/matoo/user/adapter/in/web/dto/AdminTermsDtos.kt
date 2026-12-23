package com.matoo.user.adapter.`in`.web.dto

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.model.PublishedTerms
import com.matoo.user.application.model.TermsDraft
import com.matoo.user.application.model.TermsTranslation
import com.matoo.user.application.model.TranslationDraft
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

@Schema(description = "A new terms version")
data class PublishTermsRequest(
    @field:Schema(description = "TOS, PRIVACY or MARKETING")
    val kind: String,
    @field:Schema(description = "1 to 20 characters, unique in its kind")
    val version: String,
    @field:Schema(description = "1 to 200 characters")
    val title: String,
    @field:Schema(description = "1 to 50000 characters")
    val content: String,
    @field:Schema(description = "An https address of at most 500 characters")
    val contentUrl: String? = null,
    @field:Schema(description = "Sign-up needs consent to every required version in effect")
    val required: Boolean,
    @field:Schema(description = "RFC 3339 with an offset, cut to whole seconds, not in the past and before 2038; now when absent")
    val effectiveAt: String? = null,
) {
    fun toDraft() = TermsDraft(kind, version, title, content, contentUrl, required, effectiveAt?.let(::instant))

    private companion object {
        // OffsetDateTime checks the rest, but also takes a time without seconds or an offset with them.
        val RFC_3339 = Regex(".{10}T[0-9:]{8}([.][0-9]+)?(Z|.{6})")

        fun instant(raw: String): Instant {
            if (!RFC_3339.matches(raw)) badTime()
            return try {
                OffsetDateTime.parse(raw).toInstant()
            } catch (e: DateTimeParseException) {
                badTime(e)
            }
        }

        fun badTime(cause: Throwable? = null): Nothing =
            throw DomainException(ErrorCode.BAD_REQUEST, "effectiveAt must be an RFC 3339 time with an offset", cause)
    }
}

@Schema(description = "A terms version as administrators see it")
data class AdminTermsResponse(
    val id: String,
    val kind: String,
    val version: String,
    val title: String,
    val content: String,
    val contentUrl: String?,
    val required: Boolean,
    val effectiveAt: Instant,
    val createdAt: Instant,
    @field:Schema(description = "The languages it is translated into, besides the original in ko")
    val translations: List<String>,
) {
    companion object {
        fun from(p: PublishedTerms) =
            with(p.terms) {
                AdminTermsResponse(
                    id,
                    kind.name,
                    version,
                    title,
                    content,
                    contentUrl,
                    required,
                    effectiveAt,
                    p.createdAt,
                    p.translations.map { it.tag },
                )
            }
    }
}

@Schema(description = "A translation of a terms version")
data class TranslateTermsRequest(
    @field:Schema(description = "en: the original is in ko")
    val locale: String,
    @field:Schema(description = "1 to 200 characters")
    val title: String,
    @field:Schema(description = "1 to 50000 characters")
    val content: String,
) {
    fun toDraft() = TranslationDraft(locale, title, content)
}

data class TermsTranslationResponse(
    val termsId: String,
    val locale: String,
    val title: String,
    val content: String,
    val createdAt: Instant,
) {
    companion object {
        fun from(t: TermsTranslation) = TermsTranslationResponse(t.termsId, t.locale.tag, t.title, t.content, t.createdAt)
    }
}
