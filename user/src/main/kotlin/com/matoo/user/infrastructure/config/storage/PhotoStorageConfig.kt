package com.matoo.user.infrastructure.config.storage

import com.matoo.core.storage.StorageConfig
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

/** The store of profile photos; imported from a scanned class, so persistence slices start without it. */
@Configuration
@Import(StorageConfig::class)
class PhotoStorageConfig
