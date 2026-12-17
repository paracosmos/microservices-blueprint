package com.matoo.core.support.query

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals

class SortTest {
    private enum class Field { CREATED_AT, NAME }

    private val fields = mapOf("createdAt" to Field.CREATED_AT, "name" to Field.NAME)
    private val default = Sort.desc(Field.CREATED_AT)

    @Test
    fun `an absent or empty sort is the default`() {
        assertEquals(default, Sort.parse(null, fields, default))
        assertEquals(default, Sort.parse("", fields, default))
    }

    @Test
    fun `a listed field sorts both ways`() {
        assertEquals(Sort.asc(Field.NAME), Sort.parse("name,asc", fields, default))
        assertEquals(Sort.desc(Field.NAME), Sort.parse("name,desc", fields, default))
    }

    @ParameterizedTest
    @ValueSource(strings = ["createdAt", "createdAt,DESC", "createdat,asc", "title,asc", "createdAt,asc,name", "createdAt, asc", ",asc"])
    fun `anything else is 400 and names the fields`(raw: String) {
        val e = assertThrows<DomainException> { Sort.parse(raw, fields, default) }

        assertEquals(ErrorCode.BAD_REQUEST, e.errorCode)
        assertEquals("sort must be <field>,asc or <field>,desc; fields: createdAt, name", e.message)
    }
}
