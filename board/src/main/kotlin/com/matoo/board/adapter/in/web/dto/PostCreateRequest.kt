package com.matoo.board.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

data class PostCreateRequest(
    @Schema(description = "Post title", example = "Today's notice", requiredMode = Schema.RequiredMode.REQUIRED)
    val title: String,
    @Schema(description = "Post body", example = "This is the body.", requiredMode = Schema.RequiredMode.REQUIRED)
    val content: String,
)
