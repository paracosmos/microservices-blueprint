package com.matoo.gateway.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Configuration

@Configuration
@ConfigurationProperties(prefix = "router")
class WhitelistConfig {
    var whitelist: List<String> = emptyList()
}
