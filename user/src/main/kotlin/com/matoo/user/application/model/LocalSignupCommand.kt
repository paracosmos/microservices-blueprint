package com.matoo.user.application.model

data class LocalSignupCommand(
    val email: String,
    val password: String,
    val name: String?,
    /** From TermsUseCase.signUpConsents, which checked them against the terms in effect. */
    val consents: SignUpConsents = SignUpConsents.NONE,
) {
    override fun toString(): String = "LocalSignupCommand(masked, name=$name)"
}
