package com.matoo.core.support.query

/** One page of results with the total across all pages. */
data class Page<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
) {
    constructor(items: List<T>, query: PageQuery, totalElements: Long) : this(items, query.page, query.size, totalElements)
}
