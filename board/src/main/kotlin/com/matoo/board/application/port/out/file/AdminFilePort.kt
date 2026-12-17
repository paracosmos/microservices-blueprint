package com.matoo.board.application.port.out.file

import com.matoo.board.application.model.AdminFile
import com.matoo.board.application.model.FileFilter
import com.matoo.board.application.model.FileSort
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort

/** Files as administrators see them, deleted ones included; [AdminFile.url] is left to the caller. */
interface AdminFilePort {
    fun find(id: IdType): AdminFile?

    fun search(
        filter: FileFilter,
        page: PageQuery,
        sort: Sort<FileSort>,
    ): Page<AdminFile>
}
