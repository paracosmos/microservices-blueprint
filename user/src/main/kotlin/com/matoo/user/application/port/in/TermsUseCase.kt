package com.matoo.user.application.port.`in`

import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.user.application.model.Consents
import com.matoo.user.application.model.SignUpConsents
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.terms.ConsentRecord
import com.matoo.user.domain.model.terms.Terms

/** Terms are read in the asked language; a version without a translation comes in the original. */
interface TermsUseCase {
    suspend fun inEffect(locale: SupportedLocale): List<Terms>

    suspend fun versions(
        kind: String,
        locale: SupportedLocale,
    ): List<Terms>

    /** Every id must be a version in effect, shown in [locale], and every required one must be listed. */
    suspend fun signUpConsents(
        ids: List<String>,
        locale: SupportedLocale,
    ): SignUpConsents

    suspend fun status(
        userId: String,
        locale: SupportedLocale,
    ): Consents

    /** Records agreements and withdrawals of versions in effect, shown in [locale]; an unchanged answer adds no entry. */
    suspend fun answer(
        userId: String,
        answers: List<Pair<String, Boolean>>,
        locale: SupportedLocale,
    )

    suspend fun history(
        userId: String,
        page: PageQuery,
    ): Page<ConsentRecord>
}
