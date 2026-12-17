package com.matoo.core.support.query

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * The conditions of a native list query, for rows `@SQLRestriction` hides from JPA. Conditions and
 * columns are constants in the code; every value is bound.
 */
class SqlFilter {
    private val conditions = mutableListOf<String>()
    internal val values = MapSqlParameterSource()

    fun and(
        condition: String,
        vararg params: Pair<String, Any>,
    ): SqlFilter {
        conditions += condition
        params.forEach { (name, value) -> values.addValue(name, value) }
        return this
    }

    /** Rows whose [column] lies in [range]. */
    fun within(
        column: String,
        range: DateRange,
    ): SqlFilter {
        range.startInclusive?.let { and("$column >= :rangeStart", "rangeStart" to it.toSqlTime()) }
        range.endExclusive?.let { and("$column < :rangeEnd", "rangeEnd" to it.toSqlTime()) }
        return this
    }

    /** Rows where any of [columns] contains [text], ignoring case. No index helps: for administrators, not for public search. */
    fun containing(
        text: SearchText,
        vararg columns: String,
    ): SqlFilter =
        and(
            columns.joinToString(" or ", "(", ")") { "lower($it) like :searchText escape '!'" },
            "searchText" to LikePattern.containing(text),
        )

    internal fun where(): String = if (conditions.isEmpty()) "" else conditions.joinToString(" and ", " where ")
}

/** One [page] of the rows of [table] that [filter] matches, and their total. */
@Suppress("LongParameterList") // The parts of one SELECT.
fun <T : Any> NamedParameterJdbcTemplate.page(
    columns: String,
    table: String,
    filter: SqlFilter,
    order: String,
    page: PageQuery,
    map: (ResultSet) -> T,
): Page<T> {
    val from = " from $table${filter.where()}"
    val total = queryForObject("select count(*)$from", filter.values, Long::class.java) ?: 0L
    filter.values.addValue("pageLimit", page.limit).addValue("pageOffset", page.offset)
    val items: List<T> =
        query("select $columns$from order by $order limit :pageLimit offset :pageOffset", filter.values) { rs, _ -> map(rs) }
    return Page(items, page, total)
}

/** The PostgreSQL driver binds no Instant. */
fun Instant.toSqlTime(): OffsetDateTime = atOffset(ZoneOffset.UTC)

/** The time in [column], or null. */
fun ResultSet.instant(column: String): Instant? = getObject(column, OffsetDateTime::class.java)?.toInstant()
