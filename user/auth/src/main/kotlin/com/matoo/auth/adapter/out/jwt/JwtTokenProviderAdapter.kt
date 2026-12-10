package com.matoo.auth.adapter.out.jwt

import com.matoo.auth.application.port.out.TokenProviderPort
import com.matoo.auth.domain.model.TokenPair
import com.matoo.core.constant.TraceConstants
import com.matoo.core.util.JwtUtil
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

/**
 * Issues RS256 tokens with one private key (`APP__AUTH__JWT__PRIVATE_KEY_PEM`, as in the Rust
 * services). The edge proxy (Envoy) verifies access tokens against the JWKS that
 * [com.matoo.auth.adapter.in.web.JwksController] publishes and checks the same issuer and
 * audience, so these values and the Envoy config (deploy/envoy, deploy/helm) must change together.
 * Refresh tokens carry a different audience, so the edge rejects them as access tokens.
 */
@Component
class JwtTokenProviderAdapter(
    @param:Value("\${jwt.private-key}") privateKeyPem: String,
    @param:Value("\${jwt.issuer}") private val issuer: String,
    @param:Value("\${jwt.audience}") private val audience: String,
    @param:Value("\${jwt.key-id}") private val keyId: String,
) : TokenProviderPort {
    private val privateKey = JwtUtil.privateKey(privateKeyPem)

    override fun generate(
        userId: String,
        claims: Map<String, Any>?,
    ): TokenPair =
        TokenPair(
            accessToken =
                JwtUtil.generateToken(
                    subject = userId,
                    privateKey = privateKey,
                    claims = claims,
                    ttl = TraceConstants.ACCESS_TOKEN_TTL,
                    issuer = issuer,
                    audience = audience,
                    keyId = keyId,
                ),
            refreshToken =
                JwtUtil.generateToken(
                    subject = userId,
                    privateKey = privateKey,
                    claims = claims,
                    ttl = TraceConstants.REFRESH_TOKEN_TTL,
                    issuer = issuer,
                    audience = "$audience$REFRESH_AUDIENCE_SUFFIX",
                    keyId = keyId,
                ),
        )

    companion object {
        const val REFRESH_AUDIENCE_SUFFIX = "-refresh"
    }
}
