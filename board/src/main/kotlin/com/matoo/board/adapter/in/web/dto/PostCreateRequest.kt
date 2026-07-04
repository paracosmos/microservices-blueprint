package com.matoo.board.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

data class PostCreateRequest(
    @Schema(description = "게시글 제목", example = "오늘의 공지", requiredMode = Schema.RequiredMode.REQUIRED)
    val title: String,
    @Schema(description = "게시글 본문", example = "본문 내용입니다.", requiredMode = Schema.RequiredMode.REQUIRED)
    val content: String,
)
