package com.matoo.user.application.port.out

import com.matoo.user.application.model.AgreeTermCommand

fun interface UserTermsAgreementCommandPort {
    /**
     * Records consent idempotently: returns true if already agreed
     */
    fun agree(
        userId: String,
        agreeTermCommand: AgreeTermCommand,
    )
}
