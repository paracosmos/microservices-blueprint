package com.matoo.core.support.query

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

enum class SortDirection {
    ASC,
    DESC,
}

/**
 * How a list is ordered. Rows with the same value follow their id in the same direction, so no row
 * repeats or goes missing between pages.
 */
data class Sort<F>(
    val field: F,
    val direction: SortDirection,
) {
    companion object {
        fun <F> asc(field: F) = Sort(field, SortDirection.ASC)

        fun <F> desc(field: F) = Sort(field, SortDirection.DESC)

        /**
         * `<field>,asc` or `<field>,desc`, case included; [default] when absent or empty, 400 otherwise.
         * [fields] maps the names clients use to the fields, so a client never names a column.
         */
        fun <F : Any> parse(
            raw: String?,
            fields: Map<String, F>,
            default: Sort<F>,
        ): Sort<F> {
            if (raw.isNullOrEmpty()) return default
            val field = fields[raw.substringBefore(',')] ?: refuse(fields.keys)
            return when (raw.substringAfter(',', "")) {
                "asc" -> asc(field)
                "desc" -> desc(field)
                else -> refuse(fields.keys)
            }
        }

        private fun refuse(names: Set<String>): Nothing =
            throw DomainException(
                ErrorCode.BAD_REQUEST,
                "sort must be <field>,asc or <field>,desc; fields: ${names.joinToString()}",
            )
    }
}
