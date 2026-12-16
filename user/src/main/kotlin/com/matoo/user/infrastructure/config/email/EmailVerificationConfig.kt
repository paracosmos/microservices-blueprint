package com.matoo.user.infrastructure.config.email

import com.matoo.user.adapter.out.cache.VerificationTokenRedisAdapter
import com.matoo.user.application.port.out.VerificationTokenPort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.ReactiveRedisTemplate

@Configuration
class EmailVerificationConfig {
    @Bean
    fun verificationTokens(
        redisTemplate: ReactiveRedisTemplate<String, String>,
        properties: EmailProperties,
    ): VerificationTokenPort = VerificationTokenRedisAdapter(redisTemplate, properties.verificationDailyLimit)
}
