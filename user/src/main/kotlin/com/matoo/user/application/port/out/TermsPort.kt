package com.matoo.user.application.port.out

import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.user.application.model.PublishedTerms
import com.matoo.user.domain.model.terms.ConsentAction
import com.matoo.user.domain.model.terms.ConsentRecord
import com.matoo.user.domain.model.terms.Terms
import com.matoo.user.domain.model.terms.TermsKind
import java.time.Instant

/** Terms versions and the append-only consent history. Blocking; call inside a transaction block. */
interface TermsPort {
    /** The newest version of each kind with `effectiveAt <= now`. */
    fun inEffect(now: Instant): List<Terms>

    /** Every version of a kind, newest first. */
    fun versions(kind: TermsKind): List<Terms>

    /** A page of the versions of [kind] (null: of all), newest first. */
    fun page(
        kind: TermsKind?,
        page: PageQuery,
    ): Page<PublishedTerms>

    /** Adds a version; a taken version or effective time of its kind fails the transaction. */
    fun insert(new: PublishedTerms)

    /** The newest entry of a member for each listed terms id that has one. */
    fun latestConsents(
        userId: String,
        termsIds: Collection<String>,
    ): List<ConsentRecord>

    /** A page of a member's history, newest first, and the total count. */
    fun history(
        userId: String,
        page: PageQuery,
    ): Pair<List<ConsentRecord>, Long>

    /** The member's last entry number, 0 if none. */
    fun lastSeq(userId: String): Long

    /** Appends entries numbered after [lastSeq]; a taken number fails the transaction. */
    fun append(
        userId: String,
        lastSeq: Long,
        entries: List<Pair<String, ConsentAction>>,
        at: Instant,
    )
}
