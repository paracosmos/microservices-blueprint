package com.matoo.board.application.service.file

import com.matoo.board.application.model.FileInfo
import com.matoo.board.application.model.PresignCommand
import com.matoo.board.application.model.PresignResult
import com.matoo.board.application.model.StoredObjectHead
import com.matoo.board.application.port.`in`.FileUseCase
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileQueryPort
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.application.port.out.requireActive
import com.matoo.board.domain.model.File
import com.matoo.board.domain.model.FileStatus
import com.matoo.board.domain.model.FileType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import kotlinx.coroutines.CancellationException
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Duration
import java.time.Instant

/** Every request checks the member first, so a withdrawn one learns nothing about files; the sweep acts for no member. */
@Service
class FileService(
    private val storagePort: FileStoragePort,
    private val fileCommandPort: FileCommandPort,
    private val fileQueryPort: FileQueryPort,
    private val txExecutor: TxExecutor,
    private val memberPort: MemberPort,
) : FileUseCase {
    private val storage = storagePort.provider()

    override suspend fun delete(
        userId: String,
        fileId: String,
    ): Boolean {
        memberPort.requireActive(userId)
        val file = txExecutor.readTx { fileQueryPort.findById(fileId) } ?: return false
        // Someone else's file reads as missing, so a file id reveals nothing (IDOR prevention).
        if (!file.isOwnedBy(userId)) return false
        // Delete from storage first (a missing object is not an error), then soft-delete in the database.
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
        memberPort.requireActive(userId)
        val type = FileType.declared(command.contentType)
        if (command.size <= 0) throw DomainException(ErrorCode.BAD_REQUEST, "size must be positive")
        File.requireWithinSizeLimit(command.size)
        val fileId = CoreUtil.generateId()
        val key = storageKey(fileId, type)
        // The signed upload is not trusted to bind type or size: the callback checks the stored bytes.
        val presigned =
            storagePort.signUpload(
                key = key,
                contentType = type.mimeType,
                size = command.size,
            )
        txExecutor.tx {
            fileCommandPort.save(
                File(
                    fileId = fileId,
                    userId = userId,
                    storageKey = key,
                    storage = storage,
                    fileName = displayName(command.fileName),
                    mimeType = type.mimeType,
                    fileSize = command.size,
                ),
            )
        }
        return PresignResult(
            fileId = fileId,
            uploadUrl = presigned.uploadUrl,
            method = presigned.method,
            headers = presigned.headers,
            expiresIn = presigned.expiresIn,
            url = storagePort.publicUrl(key),
        )
    }

    // Guard-clause early returns (not found / IDOR / already-active / missing object) keep the
    // authorization ordering explicit; collapsing them would hurt readability.
    @Suppress("ReturnCount")
    override suspend fun presignCallback(
        userId: String,
        fileId: String,
    ): FileInfo? {
        memberPort.requireActive(userId)
        val file = txExecutor.readTx { fileQueryPort.findById(fileId) } ?: return null
        // Check the owner before returning ACTIVE, so another user's fileId cannot leak storageKey/fileName/mimeType (IDOR prevention).
        if (!file.isOwnedBy(userId)) return null
        if (file.status == FileStatus.ACTIVE) return info(file)

        val head = storagePort.readHead(file.storageKey, FileType.SIGNATURE_LENGTH) ?: return null
        rejectUnlessMatches(file, head)

        if (txExecutor.tx { fileCommandPort.markUploaded(fileId, userId) }) return info(file)
        // Another callback activated it first, or a delete won the race.
        return txExecutor
            .readTx { fileQueryPort.findById(fileId) }
            ?.takeIf { it.isOwnedBy(userId) && it.status == FileStatus.ACTIVE }
            ?.let { info(it) }
    }

    override suspend fun sweepStalePending(now: Instant): Int {
        val stale = txExecutor.readTx { fileQueryPort.findStalePending(now.minus(PENDING_TTL), SWEEP_BATCH) }
        return stale.count { sweep(it) }
    }

    // Claimed first and only while pending, so a late callback that activated it wins.
    // The row goes only after its object, so a failed delete is retried on the next pass.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun sweep(file: File): Boolean {
        if (!txExecutor.tx { fileCommandPort.claimPending(file.fileId) }) return false
        return try {
            storagePort.delete(file.storageKey)
            txExecutor.tx { fileCommandPort.purge(file.fileId) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("could not remove the unconfirmed object {}", file.storageKey, e)
            false
        }
    }

    private fun info(file: File) =
        FileInfo(
            fileId = file.fileId,
            fileName = file.fileName,
            mimeType = file.mimeType,
            size = file.fileSize,
            url = storagePort.publicUrl(file.storageKey),
        )

    // A stored object that differs from what was signed is removed, then refused (400, 413 or 415).
    // The record stays pending, so the sweep removes a re-upload to the still valid URL as well.
    private suspend fun rejectUnlessMatches(
        file: File,
        head: StoredObjectHead,
    ) {
        val failure = runCatching { verifyStoredObject(file, head) }.exceptionOrNull() ?: return
        storagePort.delete(file.storageKey)
        throw failure
    }

    // An unknown size (negative) counts as too large; the stored Content-Type is what the store serves.
    private fun verifyStoredObject(
        file: File,
        head: StoredObjectHead,
    ) {
        File.requireWithinSizeLimit(if (head.size < 0) Long.MAX_VALUE else head.size)
        if (head.size != file.fileSize) throw DomainException(ErrorCode.BAD_REQUEST, "size differs from the presign")
        val served =
            head.contentType
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase()
        if (served != file.mimeType || FileType.detect(head.prefix).mimeType != file.mimeType) {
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
        val logger: Logger = LoggerFactory.getLogger(FileService::class.java)
        const val MAX_NAME_LENGTH = 255
        const val SWEEP_BATCH = 100

        // Longer than the longest signed upload URL (2 hours), so no upload can land after the sweep.
        val PENDING_TTL: Duration = Duration.ofHours(3)
    }
}
