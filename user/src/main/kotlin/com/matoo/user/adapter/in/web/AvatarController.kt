package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.model.AvatarView
import com.matoo.user.application.model.Photo
import com.matoo.user.application.port.`in`.AvatarUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.core.io.buffer.DataBufferLimitException
import org.springframework.core.io.buffer.DataBufferUtils
import org.springframework.http.ResponseEntity
import org.springframework.http.server.reactive.ServerHttpRequest
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import io.swagger.v3.oas.annotations.parameters.RequestBody as ApiBody

@Tag(name = "Profile photo", description = "The member's own photo")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/users/me/avatar")
class AvatarController(
    private val avatars: AvatarUseCase,
) {
    @Operation(
        summary = "Upload a profile photo",
        description =
            "Replaces the caller's uploaded photo. The body is the image itself: WebP or JPEG, told by its bytes, square, " +
                "at most 512 pixels a side and 512 KB. EXIF, XMP and comments are dropped before it is stored. " +
                "400 for a damaged, moving or wrongly sized image, 409 while another change of the account runs, " +
                "413 over 512 KB, 415 for another type, 503 while storage is off or does not answer.",
        requestBody = ApiBody(content = [Content(mediaType = "image/webp"), Content(mediaType = "image/jpeg")]),
    )
    @PutMapping
    suspend fun upload(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        request: ServerHttpRequest,
    ): AvatarView = avatars.upload(userId, image(request))

    @Operation(
        summary = "Delete the uploaded photo",
        description = "Deletes the caller's upload, if any (204). The photo of a linked provider shows again.",
    )
    @DeleteMapping
    suspend fun remove(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<Unit> {
        avatars.remove(userId)
        return ResponseEntity.noContent().build()
    }

    // Read by hand: the codecs' own limit is below the size of a photo.
    private suspend fun image(request: ServerHttpRequest): ByteArray =
        try {
            DataBufferUtils.join(request.body, Photo.MAX_BYTES).awaitSingleOrNull()?.bytes() ?: ByteArray(0)
        } catch (e: DataBufferLimitException) {
            throw DomainException(ErrorCode.PAYLOAD_TOO_LARGE, "the photo must be at most 512 KB", e)
        }

    private fun DataBuffer.bytes(): ByteArray =
        try {
            ByteArray(readableByteCount()).also { read(it) }
        } finally {
            DataBufferUtils.release(this)
        }
}
