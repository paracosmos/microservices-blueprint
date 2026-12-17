package com.matoo.board.application.port.out.file

import com.matoo.board.domain.model.File
import com.matoo.core.constant.IdType
import com.matoo.core.port.CommandPort
import java.time.Instant

interface FileCommandPort : CommandPort<File> {
    /**
     * Soft-deletes a live file; false when there was none. One created after [uploadableSince] goes back to
     * pending: its upload address still works, so the sweep deletes the object once more.
     */
    fun deleteById(
        id: IdType,
        uploadableSince: Instant,
    ): Boolean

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
