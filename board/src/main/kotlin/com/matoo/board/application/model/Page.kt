package com.matoo.board.application.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

/** One page of results with the total across all pages. */
data class Page<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
) {
    companion object {
        const val DEFAULT_SIZE = 20
        const val MAX_SIZE = 100

        /** The deepest page, so offsets stay bounded on public endpoints. */
        const val MAX_PAGE = 1_000

        /** The size to use (0 means [DEFAULT_SIZE]); a page or size out of range is 400, as in the Rust service. */
        fun sizeFor(
            page: Int,
            size: Int,
        ): Int {
            if (size !in 0..MAX_SIZE) throw DomainException(ErrorCode.BAD_REQUEST, "size must be between 0 and $MAX_SIZE")
            if (page !in 0..MAX_PAGE) throw DomainException(ErrorCode.BAD_REQUEST, "page must be between 0 and $MAX_PAGE")
            return if (size == 0) DEFAULT_SIZE else size
        }
    }
}
