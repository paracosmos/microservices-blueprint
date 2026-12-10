package com.matoo.auth.adapter.out.jwt

import com.matoo.auth.application.port.out.TokenProviderPort
import com.matoo.auth.domain.model.IssuedToken
import com.matoo.auth.domain.model.Member
import com.matoo.core.util.JwtUtil
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Issues RS256 access tokens with one private key (`APP__AUTH__JWT__PRIVATE_KEY_PEM`, as in the
 * Rust services). The edge proxy (Envoy) verifies them against the JWKS that
 * [com.matoo.auth.adapter.in.web.JwksController] publishes and checks the same issuer and
 * audience, so these values and the Envoy config (deploy/envoy, deploy/helm) must change together.
 * Claims: sub, iss, aud, iat, exp, jti, and role for admins only. No personal data.
 */
@Component
class JwtTokenProviderAdapter(
    @param:Value("\${jwt.private-key}") privateKeyPem: String,
    @param:Value("\${jwt.issuer}") private val issuer: String,
    @param:Value("\${jwt.audience}") private val audience: String,
    @param:Value("\${jwt.key-id}") private val keyId: String,
    @param:Value("\${jwt.access-ttl-secs}") private val accessTtlSecs: Long,
) : TokenProviderPort {
    private val privateKey = JwtUtil.privateKey(privateKeyPem)

    override fun issue(member: Member): IssuedToken {
        val claims =
            buildMap<String, Any> {
                put("jti", UUID.randomUUID().toString())
                member.role?.let { put("role", it) }
            }
        val token =
            JwtUtil.generateToken(
                subject = member.id,
                privateKey = privateKey,
                claims = claims,
                ttl = accessTtlSecs * MILLIS,
                issuer = issuer,
                audience = audience,
                keyId = keyId,
            )
        return IssuedToken(token, accessTtlSecs)
    }

    private companion object {
        const val MILLIS = 1000L
    }
}
