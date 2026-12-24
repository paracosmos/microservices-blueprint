package com.matoo.board.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

data class PostReportRequest(
    @field:Schema(allowableValues = ["spam", "abuse", "sexual", "privacy", "illegal", "other"])
    val reason: String,
)
