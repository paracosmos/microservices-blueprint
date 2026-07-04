package com.matoo.board.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

data class CommentCreateRequest(
    @Schema(description = "댓글 본문", example = "좋은 글이네요.", requiredMode = Schema.RequiredMode.REQUIRED)
    val content: String,
)
