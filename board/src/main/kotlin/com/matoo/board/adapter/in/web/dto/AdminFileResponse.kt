package com.matoo.board.adapter.`in`.web.dto

import com.matoo.board.application.model.AdminFile
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "An uploaded file in the administrators' list; times are epoch milliseconds")
data class AdminFileResponse(
    val id: String,
    @field:Schema(nullable = true)
    val ownerId: String?,
    @field:Schema(description = "As the uploader named it", nullable = true)
    val fileName: String?,
    @field:Schema(nullable = true)
    val mimeType: String?,
    @field:Schema(description = "Bytes", nullable = true)
    val size: Long?,
    @field:Schema(allowableValues = ["pending", "active", "deleted"])
    val status: String,
    @field:Schema(description = "Null for a deleted file and while file storage is off", nullable = true)
    val url: String?,
    @field:Schema(nullable = true)
    val createdAt: Long?,
    @field:Schema(nullable = true)
    val deletedAt: Long?,
) {
    companion object {
        fun from(file: AdminFile) =
            AdminFileResponse(
                file.id,
                file.ownerId,
                file.fileName,
                file.mimeType,
                file.size,
                file.state.value,
                file.url,
                file.createdAt?.toEpochMilli(),
                file.deletedAt?.toEpochMilli(),
            )
    }
}
