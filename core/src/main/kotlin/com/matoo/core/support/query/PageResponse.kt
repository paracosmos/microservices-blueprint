package com.matoo.core.support.query

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "One page of items with the total across all pages")
data class PageResponse<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
) {
    companion object {
        fun <S, T> from(
            page: Page<S>,
            map: (S) -> T,
        ) = PageResponse(page.items.map(map), page.page, page.size, page.totalElements)
    }
}
