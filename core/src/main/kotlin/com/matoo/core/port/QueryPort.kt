package com.matoo.core.port

import com.matoo.core.constant.IdType

/** Loads the write model by id for a command (repository style); not the query side of CQRS, which returns views. */
fun interface QueryPort<T> {
    fun findById(id: IdType): T?
}
