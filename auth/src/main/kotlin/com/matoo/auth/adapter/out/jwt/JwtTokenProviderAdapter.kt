package com.matoo.auth.adapter.out.jwt

import com.matoo.auth.application.port.out.TokenProviderPort
import com.matoo.auth.domain.model.TokenPair
import com.matoo.core.constant.TraceConstants
import com.matoo.core.util.JwtUtil
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

/**
 * Issues ES256 tokens. The edge proxy (Envoy) verifies access tokens against
 * the JWKS that [com.matoo.auth.adapter.in.web.JwksController] publishes and
 * checks the same issuer and audience, so these values and the Envoy config
 * (deploy/envoy, deploy/helm) must change together.
 */
@Component
class JwtTokenProviderAdapter(
    @param:Value("\${jwt.access.private-key}") private val accessPrivateKey: String,
    @param:Value("\${jwt.refresh.private-key}") private val refreshPrivateKey: String,
    @param:Value("\${jwt.issuer}") private val issuer: String,
    @param:Value("\${jwt.audience}") private val audience: String,
    @param:Value("\${jwt.key-id}") private val keyId: String,
) : TokenProviderPort {
    override fun generate(
        userId: String,
        claims: Map<String, Any>?,
    ): TokenPair {
        val accessToken =
            JwtUtil.generateToken(
                subject = userId,
                privateKeyString = accessPrivateKey,
                claims = claims,
                ttl = TraceConstants.ACCESS_TOKEN_TTL,
                issuer = issuer,
                audience = audience,
                keyId = keyId,
            )
        val refreshToken =
            JwtUtil.generateToken(
                subject = userId,
                privateKeyString = refreshPrivateKey,
                claims = claims,
                ttl = TraceConstants.REFRESH_TOKEN_TTL,
                issuer = issuer,
                audience = audience,
            )
        return TokenPair(
            accessToken = accessToken,
            refreshToken = refreshToken,
        )
    }
}
