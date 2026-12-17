package com.matoo.board.adapter.out.persistence.comment

import com.matoo.board.application.model.AdminComment
import com.matoo.board.application.model.CommentFilter
import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentStatus
import com.matoo.board.application.port.out.AdminCommentPort
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.query.SqlFilter
import com.matoo.core.support.query.instant
import com.matoo.core.support.query.page
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet

/** Native SQL: the entity's @SQLRestriction hides deleted comments. */
@Repository
class AdminCommentPersistenceAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : AdminCommentPort {
    override fun search(
        filter: CommentFilter,
        page: PageQuery,
        sort: Sort<CommentSort>,
    ): Page<AdminComment> {
        val rows = SqlFilter().within("c.created_at", filter.period)
        filter.status?.let { rows.and(condition(it)) }
        filter.postId?.let { rows.and("c.post_id = :postId", "postId" to it) }
        filter.authorId?.let { rows.and("c.author_id = :authorId", "authorId" to it) }
        filter.body?.let { rows.containing(it, "c.body") }
        val column =
            when (sort.field) {
                CommentSort.CREATED_AT -> "c.created_at"
            }
        return jdbc.page(COLUMNS, TABLE, rows, "$column ${sort.direction}, c.id ${sort.direction}", page, ::toComment)
    }

    private fun condition(status: CommentStatus): String =
        when (status) {
            CommentStatus.VISIBLE -> "c.deleted_at is null"
            CommentStatus.DELETED -> "c.deleted_at is not null"
        }

    private fun toComment(rs: ResultSet) =
        AdminComment(
            id = rs.getString("id"),
            postId = rs.getString("post_id"),
            authorId = rs.getString("author_id"),
            authorNickname = rs.getString("nickname"),
            body = rs.getString("body"),
            createdAt = checkNotNull(rs.instant("created_at")),
            deletedAt = rs.instant("deleted_at"),
        )

    private companion object {
        const val COLUMNS = "c.id, c.post_id, c.author_id, m.nickname, c.body, c.created_at, c.deleted_at"
        const val TABLE = "comments c left join member_profiles m on m.user_id = c.author_id and m.status = 'active'"
    }
}
