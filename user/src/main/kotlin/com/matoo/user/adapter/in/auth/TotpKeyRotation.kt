package com.matoo.user.adapter.`in`.auth

import com.matoo.auth.application.port.out.SecretSealerPort
import com.matoo.auth.application.port.out.StoredTotp
import com.matoo.auth.infrastructure.config.AuthProperties
import com.matoo.user.application.model.TotpSecret
import com.matoo.user.application.port.`in`.TotpUseCase
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * Seals every TOTP secret an older key sealed again with the current one (APP__AUTH__MFA__KEY_VERSION), so the
 * old key can leave APP__AUTH__MFA__PREVIOUS_KEYS (NIST SP 800-57 Part 1: a retired key is kept only while data
 * still depends on it). Safe to run again; a row changed meanwhile is left for the next run.
 */
@Component
class TotpKeyRotation(
    private val properties: AuthProperties,
    private val sealer: SecretSealerPort,
    private val totpUseCase: TotpUseCase,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    data class Result(
        val resealed: Int,
        val failed: Int,
        val keyVersion: Short,
    )

    suspend fun reencrypt(): Result {
        check(properties.mfa.enabled) { "auth.mfa is off: set APP__AUTH__MFA__ENABLED=true and its keys" }
        val version = sealer.currentVersion
        var resealed = 0
        var failed = 0
        var after = ""
        while (true) {
            val batch = totpUseCase.sealedWithOtherKeys(version, after, BATCH)
            if (batch.isEmpty()) break
            after = batch.last().userId
            for (row in batch) {
                val secret = sealer.open(row.userId, StoredTotp(row.secret.sealed, row.secret.keyVersion))
                if (secret == null) {
                    failed++
                    log.error("TOTP secret not resealed: no configured key of version {} opens it", row.secret.keyVersion)
                    continue
                }
                val new = sealer.seal(row.userId, secret).let { TotpSecret(it.sealed, it.keyVersion) }
                if (totpUseCase.reseal(row.userId, row.secret, new)) resealed++
            }
        }
        log.info("TOTP secrets resealed: resealed={}, failed={}, keyVersion={}", resealed, failed, version)
        return Result(resealed, failed, version)
    }

    private companion object {
        const val BATCH = 100
    }
}
