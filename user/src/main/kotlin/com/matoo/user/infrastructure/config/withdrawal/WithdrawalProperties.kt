package com.matoo.user.infrastructure.config.withdrawal

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration

@ConfigurationProperties(prefix = "retention")
data class WithdrawalProperties(
    /** Withdrawn members can restore their account for this many days; then the purge deletes them. */
    val withdrawnMemberDays: Long = 30,
)

@Configuration
@EnableConfigurationProperties(WithdrawalProperties::class)
class WithdrawalConfig
