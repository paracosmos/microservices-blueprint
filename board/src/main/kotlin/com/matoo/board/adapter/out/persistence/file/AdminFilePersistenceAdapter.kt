package com.matoo.board.adapter.out.persistence.file

import com.matoo.board.application.model.AdminFile
import com.matoo.board.application.model.FileFilter
import com.matoo.board.application.model.FileSort
import com.matoo.board.application.model.FileState
import com.matoo.board.application.port.out.file.AdminFilePort
import com.matoo.board.domain.model.FileStatus
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.query.SqlFilter
import com.matoo.core.support.query.instant
import com.matoo.core.support.query.page
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet

/** Native SQL: the entity's @SQLRestriction hides deleted files. */
@Repository
class AdminFilePersistenceAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : AdminFilePort {
    override fun find(id: IdType): AdminFile? =
        jdbc.query("select $COLUMNS from files where id = :id", mapOf("id" to id)) { rs, _ -> toFile(rs) }.firstOrNull()

    override fun search(
        filter: FileFilter,
        page: PageQuery,
        sort: Sort<FileSort>,
    ): Page<AdminFile> {
        val rows = SqlFilter().within("created_at", filter.period)
        filter.state?.let { rows.and(condition(it)) }
        filter.ownerId?.let { rows.and("owner_id = :ownerId", "ownerId" to it) }
        val column =
            when (sort.field) {
                FileSort.CREATED_AT -> "created_at"
            }
        return jdbc.page(COLUMNS, "files", rows, "$column ${sort.direction} nulls last, id ${sort.direction}", page, ::toFile)
    }

    private fun condition(state: FileState): String =
        when (state) {
            FileState.PENDING -> "deleted_at is null and status = 'PENDING'"
            FileState.ACTIVE -> "deleted_at is null and status = 'ACTIVE'"
            FileState.DELETED -> "deleted_at is not null"
        }

    private fun toFile(rs: ResultSet) =
        AdminFile(
            id = rs.getString("id"),
            ownerId = rs.getString("owner_id"),
            fileName = rs.getString("file_name"),
            mimeType = rs.getString("mime_type"),
            size = rs.getLong("size").takeUnless { rs.wasNull() },
            storageKey = rs.getString("storage_key"),
            pending = rs.getString("status") == FileStatus.PENDING.name,
            createdAt = rs.instant("created_at"),
            deletedAt = rs.instant("deleted_at"),
        )

    private companion object {
        const val COLUMNS = "id, owner_id, file_name, mime_type, size, storage_key, status, created_at, deleted_at"
    }
}
