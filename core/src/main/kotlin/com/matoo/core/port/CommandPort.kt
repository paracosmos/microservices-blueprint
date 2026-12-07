package com.matoo.core.port

fun interface CommandPort<T> {
    fun save(data: T): T
}
