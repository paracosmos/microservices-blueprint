package com.matoo.board.infrastructure.storage

import com.matoo.board.domain.model.StorageProvider
import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "storage")
data class StorageProperties(
    // Off by default (APP__STORAGE__ENABLED); the file endpoints then answer 503 (StorageOffFilter).
    val enabled: Boolean = false,
    val provider: StorageProvider = StorageProvider.S3,
    val publicBaseUrl: String? = null,
)
