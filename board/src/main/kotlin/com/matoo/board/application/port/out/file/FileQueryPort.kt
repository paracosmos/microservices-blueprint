package com.matoo.board.application.port.out.file

import com.matoo.board.domain.model.File
import com.matoo.core.port.QueryPort
import java.time.Instant

interface FileQueryPort : QueryPort<File> {
    /** Pending files created before [before], deleted ones included, oldest first, at most [limit]. */
    fun findStalePending(
        before: Instant,
        limit: Int,
    ): List<File>
}
