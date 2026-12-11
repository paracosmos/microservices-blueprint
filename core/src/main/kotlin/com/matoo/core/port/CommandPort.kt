package com.matoo.core.port

/** Saves the write model (repository style). */
fun interface CommandPort<T> {
    fun save(data: T): T
}
