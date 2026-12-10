package com.matoo.user.adapter.out.persistence.provider

import com.matoo.user.domain.model.provider.ProviderKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProviderKeyConverterTest {
    private val converter = ProviderKeyConverter()

    @Test
    fun `providers are stored by the Rust services' names`() {
        assertEquals(
            listOf("google", "apple", "local"),
            ProviderKey.entries.map { converter.convertToDatabaseColumn(it) },
        )
        ProviderKey.entries.forEach { assertEquals(it, converter.convertToEntityAttribute(converter.convertToDatabaseColumn(it))) }
    }

    @Test
    fun `an unknown stored value is an error`() {
        assertFailsWith<IllegalArgumentException> { converter.convertToEntityAttribute("github") }
    }
}
