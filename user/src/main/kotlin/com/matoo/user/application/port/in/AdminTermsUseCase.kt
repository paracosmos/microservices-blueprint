package com.matoo.user.application.port.`in`

import com.matoo.core.constant.IdType
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.user.application.model.PublishedTerms
import com.matoo.user.application.model.TermsDraft
import com.matoo.user.application.model.TermsTranslation
import com.matoo.user.application.model.TranslationDraft
import com.matoo.user.domain.model.terms.TermsKind

/** Terms versions for administrators; 403 unless the actor is one now. Nothing changes or deletes a version. */
interface AdminTermsUseCase {
    /** Every version of [kind] (null: of all), those not yet in effect included, by effective time, newest first. */
    suspend fun published(
        actorId: IdType,
        kind: TermsKind?,
        page: PageQuery,
    ): Page<PublishedTerms>

    /** Publishes a version; 409 when the kind already has that version or effective time. */
    suspend fun publish(
        actorId: IdType,
        draft: TermsDraft,
    ): PublishedTerms

    /** Adds a translation, which nobody can change afterwards; 404 without the version, 409 when it has one in the language. */
    suspend fun translate(
        actorId: IdType,
        termsId: String,
        draft: TranslationDraft,
    ): TermsTranslation
}
