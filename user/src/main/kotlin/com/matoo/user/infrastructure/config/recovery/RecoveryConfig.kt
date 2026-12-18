package com.matoo.user.infrastructure.config.recovery

import com.matoo.user.adapter.out.cache.RecoveryCodeRedisAdapter
import com.matoo.user.application.port.out.RecoveryCodeStorePort
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.ReactiveRedisTemplate

@Configuration
@EnableConfigurationProperties(RecoveryProperties::class)
class RecoveryConfig {
    @Bean("recoveryCodeStore")
    fun recoveryCodeStore(
        redisTemplate: ReactiveRedisTemplate<String, String>,
        properties: RecoveryProperties,
    ): RecoveryCodeStorePort = RecoveryCodeRedisAdapter(redisTemplate, properties, RecoveryCodeRedisAdapter.RECOVERY_PREFIX)

    @Bean("passwordResetCodeStore")
    fun passwordResetCodeStore(
        redisTemplate: ReactiveRedisTemplate<String, String>,
        properties: RecoveryProperties,
    ): RecoveryCodeStorePort = RecoveryCodeRedisAdapter(redisTemplate, properties, RecoveryCodeRedisAdapter.RESET_PREFIX)

    @Bean("localLinkCodeStore")
    fun localLinkCodeStore(
        redisTemplate: ReactiveRedisTemplate<String, String>,
        properties: RecoveryProperties,
    ): RecoveryCodeStorePort = RecoveryCodeRedisAdapter(redisTemplate, properties, RecoveryCodeRedisAdapter.LOCAL_LINK_PREFIX)
}
