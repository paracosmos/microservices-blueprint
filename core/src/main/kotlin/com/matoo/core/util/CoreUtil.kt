package com.matoo.core.util

import com.github.f4b6a3.ulid.UlidCreator

object CoreUtil {
    fun generateId(): String = UlidCreator.getUlid().toString()
}
