package com.matoo.board.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

data class CommentCreateRequest(
    @Schema(description = "Comment body", example = "Nice post.", requiredMode = Schema.RequiredMode.REQUIRED)
    val content: String,
)
