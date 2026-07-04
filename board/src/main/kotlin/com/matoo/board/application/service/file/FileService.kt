package com.matoo.board.application.service.file

import com.matoo.board.application.model.FileInfo
import com.matoo.board.application.model.PresignCommand
import com.matoo.board.application.model.PresignResult
import com.matoo.board.application.model.toFileInfo
import com.matoo.board.application.port.`in`.FileUseCase
import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileQueryPort
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.domain.model.File
import com.matoo.board.domain.model.FileStatus
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.core.io.buffer.DataBufferUtils
import org.springframework.http.MediaType
import org.springframework.http.MediaTypeFactory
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
        val key = generateStorageKey(fileId, filePart.filename())
        val bytes = readAllBytesWithLimit(filePart)
        val fileName = filePart.filename()
        val mimeType =
            filePart
                .headers()
                .contentType
                ?.toString()
                ?.takeIf { it.isNotBlank() }
                ?: MediaTypeFactory
                    .getMediaType(fileName)
                    .map { it.toString() }
                    .orElse(MediaType.APPLICATION_OCTET_STREAM_VALUE)
        val stored =
            storagePort.upload(
                key = key,
                inputStream = bytes.inputStream(),
                contentType = mimeType,
            )
        txExecutor.tx {
            fileCommandPort.save(
                File(
                    fileId = fileId,
                    userId = userId,
                    storageKey = stored.key,
                    storage = storage,
                    fileName = fileName,
                    mimeType = mimeType,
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
            fileName = filePart.filename(),
            mimeType = filePart.headers().contentType?.toString(),
            fileSize = bytes.size.toLong(),
        )
    }

    private suspend fun readAllBytesWithLimit(filePart: FilePart): ByteArray {
        val dataBuffer = DataBufferUtils.join(filePart.content()).awaitSingle()
        return try {
            val size = dataBuffer.readableByteCount().toLong()
            File.requireWithinSizeLimit(size)
            ByteArray(size.toInt()).also { dataBuffer.read(it) }
        } finally {
            DataBufferUtils.release(dataBuffer)
        }
    }

    override suspend fun delete(
        userId: String,
        fileId: String,
    ): Boolean {
        val file = txExecutor.readTx { fileQueryPort.findById(fileId) } ?: return false
        // 소유자만 삭제 가능(IDOR 방지). 소유자 미지정(null) 파일은 허용.
        file.assertDeletableBy(userId)
        // 스토리지를 먼저 삭제(S3 delete 는 멱등) → DB soft-delete 순서.
        // 성공 응답은 실제 바이트 삭제를 보장한다(개인정보/보존 관점).
        // 스토리지 삭제 실패 시 예외로 요청이 실패하고 아무것도 커밋되지 않아 재시도 안전.
        // DB 삭제가 그 뒤 실패하면 행이 남아 재시도 가능하며, 재시도 시 스토리지 삭제는 멱등 no-op.
        storagePort.delete(file.storageKey)
        txExecutor.tx { fileCommandPort.deleteById(fileId) }
        return true
    }

    override suspend fun presign(
        userId: String,
        command: PresignCommand,
    ): PresignResult {
        val fileId = CoreUtil.generateId()
        val key = generateStorageKey(fileId, command.fileName)
        val presigned =
            storagePort.signUpload(
                key = key,
                contentType = command.contentType,
                size = command.size,
            )
        txExecutor.tx {
            fileCommandPort.save(
                File(
                    fileId = fileId,
                    userId = userId,
                    storageKey = presigned.key,
                    storage = storage,
                    fileName = command.fileName,
                    mimeType = command.contentType,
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
        // 소유자 검사를 ACTIVE 반환보다 먼저 수행해야 타인의 fileId 로 storageKey/fileName/mimeType 이 유출되지 않는다(IDOR 방지).
        // 소유자 미지정(null) 파일은 계속 허용한다.
        if (!file.isReadableBy(userId)) return null
        if (file.status == FileStatus.ACTIVE) return file.toFileInfo()

        if (!storagePort.exists(file.storageKey)) {
            return null
        }

        txExecutor.tx { fileCommandPort.markUploaded(fileId, userId) }
        return file.toFileInfo()
    }

    private fun generateStorageKey(
        fileId: String,
        fileName: String,
    ): String = "files/$fileId/$fileName"
}
