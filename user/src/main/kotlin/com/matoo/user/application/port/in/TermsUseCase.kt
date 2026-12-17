package com.matoo.user.application.port.`in`

import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.user.application.model.Consents
import com.matoo.user.application.model.SignUpConsents
import com.matoo.user.domain.model.terms.ConsentRecord
import com.matoo.user.domain.model.terms.Terms

interface TermsUseCase {
    suspend fun inEffect(): List<Terms>

    suspend fun versions(kind: String): List<Terms>

    /** Every id must be a version in effect, and every required version in effect must be listed. */
    suspend fun signUpConsents(ids: List<String>): SignUpConsents

    suspend fun status(userId: String): Consents

    /** Records agreements and withdrawals of versions in effect; an unchanged answer adds no entry. */
    suspend fun answer(
        userId: String,
        answers: List<Pair<String, Boolean>>,
    )

    suspend fun history(
        userId: String,
        page: PageQuery,
    ): Page<ConsentRecord>
}
