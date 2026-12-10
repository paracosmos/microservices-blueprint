package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.FileInfo
import com.matoo.board.application.model.PresignCommand
import com.matoo.board.application.model.PresignResult

interface FileUseCase {
    /** False when the file does not exist or is not the caller's. */
    suspend fun delete(
        userId: String,
        fileId: String,
    ): Boolean

    suspend fun presign(
        userId: String,
        command: PresignCommand,
    ): PresignResult

    /** Null when the file, or its uploaded object, does not exist or is not the caller's. */
    suspend fun presignCallback(
        userId: String,
        fileId: String,
    ): FileInfo?
}
