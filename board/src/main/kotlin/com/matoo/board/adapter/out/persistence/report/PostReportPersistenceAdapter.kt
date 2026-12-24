package com.matoo.board.adapter.out.persistence.report

import com.matoo.board.adapter.out.persistence.post.LIMIT_LOCK_WAIT
import com.matoo.board.adapter.out.persistence.post.lockTimedOut
import com.matoo.board.application.port.out.PostBusyException
import com.matoo.board.application.port.out.PostReportPort
import com.matoo.board.domain.model.ReportReason
import com.matoo.core.constant.IdType
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component

/** PostgreSQL reports of posts. */
@Component
class PostReportPersistenceAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : PostReportPort {
    override fun lockVisible(postId: IdType): IdType? {
        jdbc.jdbcTemplate.execute(LIMIT_LOCK_WAIT)
        val sql = "select author_id from posts where id = :postId and deleted_at is null and hidden_at is null for update"
        return try {
            jdbc.queryForList(sql, mapOf("postId" to postId), String::class.java).firstOrNull()
        } catch (e: DataAccessException) {
            throw if (lockTimedOut(e)) PostBusyException(e) else e
        }
    }

    override fun add(
        postId: IdType,
        reporterId: IdType,
        reason: ReportReason,
    ): Boolean =
        jdbc.update(
            "insert into post_reports (post_id, reporter_id, reason, created_at) " +
                "values (:postId, :reporterId, :reason, now()) on conflict do nothing",
            mapOf("postId" to postId, "reporterId" to reporterId, "reason" to reason.value),
        ) == 1

    override fun countOpen(postId: IdType): Long =
        jdbc.queryForObject(
            "select count(*) from post_reports where post_id = :postId and resolved_at is null",
            mapOf("postId" to postId),
            Long::class.java,
        ) ?: 0

    override fun settle(postId: IdType): Int =
        jdbc.update(
            "update post_reports set resolved_at = now() where post_id = :postId and resolved_at is null",
            mapOf("postId" to postId),
        )

    override fun forgetMember(userId: IdType) {
        jdbc.update("delete from post_reports where reporter_id = :userId", mapOf("userId" to userId))
    }
}
