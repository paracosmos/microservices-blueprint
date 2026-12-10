package com.matoo.auth.domain.service

class AuthDomainService {
    fun validateUser(userId: String) {
        require(userId.isNotBlank())
    }
}
