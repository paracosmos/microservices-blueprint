package com.matoo.board.application.port.out.file

import com.matoo.board.domain.model.File
import com.matoo.core.constant.IdType
import com.matoo.core.port.CommandPort

interface FileCommandPort : CommandPort<File> {
    fun deleteById(id: IdType)

    /** Removes the file only while it is still pending; false when it is not. */
    fun deletePendingById(id: IdType): Boolean

    /** Activates the owner's pending file; false when there is none. */
    fun markUploaded(
        fileId: String,
        userId: String,
    ): Boolean
}
