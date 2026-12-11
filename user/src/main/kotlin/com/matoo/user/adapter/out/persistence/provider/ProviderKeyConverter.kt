package com.matoo.user.adapter.out.persistence.provider

import com.matoo.user.domain.model.provider.ProviderKey
import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter

/** Stores a provider as its lowercase name (google, github, local); the Rust services store it in upper case. */
@Converter(autoApply = true)
class ProviderKeyConverter : AttributeConverter<ProviderKey, String> {
    override fun convertToDatabaseColumn(attribute: ProviderKey): String = attribute.name.lowercase()

    override fun convertToEntityAttribute(value: String): ProviderKey = ProviderKey.valueOf(value.uppercase())
}
