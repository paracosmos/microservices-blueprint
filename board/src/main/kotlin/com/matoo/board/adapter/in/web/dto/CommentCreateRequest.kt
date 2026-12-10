package com.matoo.board.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

data class CommentCreateRequest(
    @Schema(description = "Comment body (1 to 2000 characters)", example = "Nice post.", requiredMode = Schema.RequiredMode.REQUIRED)
    val body: String,
)
