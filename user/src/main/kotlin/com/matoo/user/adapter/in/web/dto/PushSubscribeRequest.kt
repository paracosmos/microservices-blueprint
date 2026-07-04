package com.matoo.user.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

data class PushSubscribeRequest(
    @Schema(
        description = "푸시 서비스 endpoint URL",
        example = "https://fcm.googleapis.com/fcm/send/abc...",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val endpoint: String,
    @Schema(description = "구독 암호화 키", requiredMode = Schema.RequiredMode.REQUIRED)
    val keys: Keys,
) {
    data class Keys(
        @Schema(description = "P-256 ECDH 공개키(base64url)", requiredMode = Schema.RequiredMode.REQUIRED)
        val p256dh: String,
        @Schema(description = "인증 시크릿(base64url)", requiredMode = Schema.RequiredMode.REQUIRED)
        val auth: String,
    )
}
