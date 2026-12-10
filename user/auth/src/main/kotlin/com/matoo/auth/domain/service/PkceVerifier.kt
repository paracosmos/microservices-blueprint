package com.matoo.auth.domain.service

/** RFC 7636 section 4.1: 43 to 128 characters from the unreserved set. */
object PkceVerifier {
    private val shape = Regex("^[A-Za-z0-9._~-]{43,128}$")

    fun isValid(verifier: String): Boolean = shape.matches(verifier)
}
