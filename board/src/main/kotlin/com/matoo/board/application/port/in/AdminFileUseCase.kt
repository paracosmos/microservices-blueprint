package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.AdminFile
import com.matoo.board.application.model.FileFilter
import com.matoo.board.application.model.FileSort
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort

/**
 * Moderation of uploaded files. Callers must have checked the admin role; a withdrawn or suspended
 * admin is refused here.
 */
interface AdminFileUseCase {
    /** Works with file storage off too. */
    suspend fun search(
        adminId: String,
        filter: FileFilter,
        page: PageQuery,
        sort: Sort<FileSort>,
    ): Page<AdminFile>

    /**
     * Deletes the object, then the file with its audit entry; 503 when storage is off or fails. A file
     * deleted soon after its upload address was given may have been uploaded again: repeating the
     * removal deletes that object as well, without a second entry.
     */
    suspend fun remove(
        adminId: String,
        fileId: String,
    )
}
