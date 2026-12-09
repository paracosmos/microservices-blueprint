package com.matoo.user.infrastructure.config.webpush

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints

@Configuration
@EnableConfigurationProperties(WebPushProperties::class)
@ImportRuntimeHints(BouncyCastleRuntimeHints::class)
class WebPushConfig
