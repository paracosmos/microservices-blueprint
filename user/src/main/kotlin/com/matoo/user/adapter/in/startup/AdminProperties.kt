package com.matoo.user.adapter.`in`.startup

import org.springframework.boot.context.properties.ConfigurationProperties

/** `admin` settings; the bootstrap pair comes from the environment only. */
@ConfigurationProperties(prefix = "admin")
data class AdminProperties(
    val bootstrapEmail: String = "",
    val bootstrapPassword: String = "",
    val localSeed: Boolean = false,
) {
    override fun toString() = "AdminProperties(bootstrapEmail=$bootstrapEmail, bootstrapPassword=***, localSeed=$localSeed)"
}
