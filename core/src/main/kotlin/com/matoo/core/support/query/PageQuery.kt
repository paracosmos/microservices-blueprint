package com.matoo.core.support.query

import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus

/** Which page of a list, counted from 0; a page or size out of range is 400. */
class PageQuery private constructor(
    val page: Int,
    val size: Int,
) {
    /** Items before this page. */
    val offset: Long get() = page.toLong() * size

    /** Most items on this page. */
    val limit: Int get() = size

    companion object {
        const val DEFAULT_SIZE = 20
        const val MAX_SIZE = 100

        /** The deepest page, so offsets stay bounded on public endpoints. */
        const val MAX_PAGE = 1_000

        /** [size] 0 means [DEFAULT_SIZE]. */
        fun of(
            page: Int = 0,
            size: Int = 0,
        ): PageQuery {
            requireStatus(page in 0..MAX_PAGE, ErrorCode.BAD_REQUEST) { "page must be between 0 and $MAX_PAGE" }
            requireStatus(size in 0..MAX_SIZE, ErrorCode.BAD_REQUEST) { "size must be between 0 and $MAX_SIZE" }
            return PageQuery(page, if (size == 0) DEFAULT_SIZE else size)
        }
    }
}
