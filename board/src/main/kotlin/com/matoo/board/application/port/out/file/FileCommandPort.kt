package com.matoo.board.application.port.out.file

import com.matoo.board.domain.model.File
import com.matoo.core.constant.IdType
import com.matoo.core.port.CommandPort

interface FileCommandPort : CommandPort<File> {
    fun deleteById(id: IdType)

    /** Soft-deletes the file if it is still pending; true while it is pending, deleted or not. */
    fun claimPending(id: IdType): Boolean

    /** Removes the row of a pending file that was soft-deleted. */
    fun purge(id: IdType): Boolean

    /** Activates the owner's pending file; false when there is none. */
    fun markUploaded(
        fileId: String,
        userId: String,
    ): Boolean
}
