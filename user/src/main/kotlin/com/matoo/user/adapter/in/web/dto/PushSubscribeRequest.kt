package com.matoo.user.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

data class PushSubscribeRequest(
    @Schema(
        description = "Push service endpoint URL",
        example = "https://fcm.googleapis.com/fcm/send/abc...",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val endpoint: String,
    @Schema(description = "Subscription encryption keys", requiredMode = Schema.RequiredMode.REQUIRED)
    val keys: Keys,
) {
    data class Keys(
        @Schema(description = "P-256 ECDH public key (base64url)", requiredMode = Schema.RequiredMode.REQUIRED)
        val p256dh: String,
        @Schema(description = "Auth secret (base64url)", requiredMode = Schema.RequiredMode.REQUIRED)
        val auth: String,
    )
}
