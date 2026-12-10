package com.matoo.board.application.service.file

import com.matoo.board.application.model.FileInfo
import com.matoo.board.application.model.PresignCommand
import com.matoo.board.application.model.PresignResult
import com.matoo.board.application.model.StoredObjectHead
import com.matoo.board.application.model.toFileInfo
import com.matoo.board.application.port.`in`.FileUseCase
import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileQueryPort
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.domain.model.File
import com.matoo.board.domain.model.FileStatus
import com.matoo.board.domain.model.FileType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.core.io.buffer.DataBufferLimitException
import org.springframework.core.io.buffer.DataBufferUtils
import org.springframework.http.codec.multipart.FilePart
import org.springframework.stereotype.Service

@Service
class FileService(
    private val storagePort: FileStoragePort,
    private val fileCommandPort: FileCommandPort,
    private val fileQueryPort: FileQueryPort,
    private val txExecutor: TxExecutor,
) : FileUseCase {
    private val storage = storagePort.provider()

    override suspend fun upload(
        userId: String,
        filePart: FilePart,
    ): FileInfo {
        val fileId = CoreUtil.generateId()
        val bytes = readAllBytesWithLimit(filePart)
        val type = FileType.detect(bytes)
        val fileName = displayName(filePart.filename())
        val stored =
            storagePort.upload(
                key = storageKey(fileId, type),
                inputStream = bytes.inputStream(),
                contentType = type.mimeType,
            )
        txExecutor.tx {
            fileCommandPort.save(
                File(
                    fileId = fileId,
                    userId = userId,
                    storageKey = stored.key,
                    storage = storage,
                    fileName = fileName,
                    mimeType = type.mimeType,
                    fileSize = bytes.size.toLong(),
                    status = FileStatus.ACTIVE,
                ),
            )
        }
        return FileInfo(
            fileId = fileId,
            userId = userId,
            storageKey = stored.key,
            url = stored.url,
            fileName = fileName,
            mimeType = type.mimeType,
            fileSize = bytes.size.toLong(),
        )
    }

    // Stops reading past the limit, so an oversized upload is never held in memory whole.
    private suspend fun readAllBytesWithLimit(filePart: FilePart): ByteArray {
        val dataBuffer =
            try {
                DataBufferUtils.join(filePart.content(), File.MAX_BYTES.toInt()).awaitSingle()
            } catch (e: DataBufferLimitException) {
                throw DomainException(ErrorCode.PAYLOAD_TOO_LARGE, "Payload Too Large", e)
            }
        return try {
            ByteArray(dataBuffer.readableByteCount()).also { dataBuffer.read(it) }
        } finally {
            DataBufferUtils.release(dataBuffer)
        }
    }

    override suspend fun delete(
        userId: String,
        fileId: String,
    ): Boolean {
        val file = txExecutor.readTx { fileQueryPort.findById(fileId) } ?: return false
        // Only the owner can delete (IDOR prevention); a file without an owner is refused.
        file.assertDeletableBy(userId)
        // Delete from storage first (S3 delete is idempotent), then soft-delete in the database.
        // A success response guarantees the bytes are really deleted (privacy and retention).
        // If the storage delete fails, the request fails with an exception and nothing is committed, so a retry is safe.
        // If the database delete fails after that, the row remains for a retry, and the storage delete on retry is an idempotent no-op.
        storagePort.delete(file.storageKey)
        txExecutor.tx { fileCommandPort.deleteById(fileId) }
        return true
    }

    override suspend fun presign(
        userId: String,
        command: PresignCommand,
    ): PresignResult {
        val type = FileType.declared(command.contentType)
        File.requireWithinSizeLimit(command.size)
        val fileId = CoreUtil.generateId()
        // The signed upload is not trusted to bind type or size: the callback checks the stored bytes.
        val presigned =
            storagePort.signUpload(
                key = storageKey(fileId, type),
                contentType = type.mimeType,
                size = command.size,
            )
        txExecutor.tx {
            fileCommandPort.save(
                File(
                    fileId = fileId,
                    userId = userId,
                    storageKey = presigned.key,
                    storage = storage,
                    fileName = displayName(command.fileName),
                    mimeType = type.mimeType,
                    fileSize = command.size,
                ),
            )
        }
        return PresignResult(
            uploadUrl = presigned.uploadUrl,
            fileId = fileId,
            expiresInSec = presigned.expiresInSec,
            url = presigned.url,
        )
    }

    // Guard-clause early returns (not found / IDOR / already-active / missing object) keep the
    // authorization ordering explicit; collapsing them would hurt readability.
    @Suppress("ReturnCount")
    override suspend fun presignCallback(
        userId: String,
        fileId: String,
    ): FileInfo? {
        val file = txExecutor.readTx { fileQueryPort.findById(fileId) } ?: return null
        // Check the owner before returning ACTIVE, so another user's fileId cannot leak storageKey/fileName/mimeType (IDOR prevention).
        if (!file.isReadableBy(userId)) return null
        if (file.status == FileStatus.ACTIVE) return file.toFileInfo()

        val head = storagePort.readHead(file.storageKey, FileType.SIGNATURE_LENGTH) ?: return null
        rejectUnlessMatches(file, head)

        txExecutor.tx { fileCommandPort.markUploaded(fileId, userId) }
        return file.toFileInfo()
    }

    // A stored object whose real size or content differs from what was signed is removed, then refused (413 or 415).
    private suspend fun rejectUnlessMatches(
        file: File,
        head: StoredObjectHead,
    ) {
        val failure = runCatching { verifyStoredObject(file, head) }.exceptionOrNull() ?: return
        storagePort.delete(file.storageKey)
        txExecutor.tx { fileCommandPort.deleteById(file.fileId) }
        throw failure
    }

    // An unknown size (negative) counts as too large.
    private fun verifyStoredObject(
        file: File,
        head: StoredObjectHead,
    ) {
        File.requireWithinSizeLimit(if (head.size < 0) Long.MAX_VALUE else head.size)
        if (FileType.detect(head.prefix).mimeType != file.mimeType) {
            throw DomainException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "Unsupported Media Type")
        }
    }

    // The key is the server's id and the detected type only; the client's name never reaches storage.
    private fun storageKey(
        fileId: String,
        type: FileType,
    ): String = "files/$fileId.${type.extension}"

    // The client's name is kept for display only: path parts, control and bidi format characters dropped, capped in code points.
    private fun displayName(name: String): String =
        name
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
            .let { it.take(it.offsetByCodePoints(0, minOf(MAX_NAME_LENGTH, it.codePointCount(0, it.length)))) }
            .ifBlank { "file" }

    private companion object {
        const val MAX_NAME_LENGTH = 255
    }
}
