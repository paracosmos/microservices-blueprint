package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.application.model.AdminPost
import com.matoo.board.application.model.AdminPostSummary
import com.matoo.board.application.model.PostFilter
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostStatus
import com.matoo.board.application.model.ReasonCount
import com.matoo.board.application.port.out.AdminPostPort
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.query.SqlFilter
import com.matoo.core.support.query.instant
import com.matoo.core.support.query.page
import com.matoo.core.support.query.toSqlTime
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Types
import java.time.Instant

/** Native SQL: the entity's @SQLRestriction hides deleted posts. */
@Repository
class AdminPostPersistenceAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : AdminPostPort {
    override fun find(id: IdType): AdminPost? =
        jdbc
            .query("select $COLUMNS, p.content from $TABLE where p.id = :id", mapOf("id" to id)) { rs, _ ->
                AdminPost(toSummary(rs), rs.getString("content"))
            }.firstOrNull()
            ?.let { if (it.summary.openReports > 0) it.copy(reportReasons = reportReasons(id)) else it }

    private fun reportReasons(id: IdType): List<ReasonCount> =
        jdbc.query(
            "select reason, count(*) as reports from post_reports where post_id = :id and resolved_at is null " +
                "group by reason order by reports desc, reason",
            mapOf("id" to id),
        ) { rs, _ -> ReasonCount(rs.getString("reason"), rs.getLong("reports")) }

    override fun search(
        filter: PostFilter,
        page: PageQuery,
        sort: Sort<PostSort>,
    ): Page<AdminPostSummary> {
        val rows = SqlFilter().within("p.created_at", filter.period)
        filter.status?.let { rows.and(condition(it)) }
        filter.authorId?.let { rows.and("p.author_id = :authorId", "authorId" to it) }
        if (filter.reported) rows.and("p.deleted_at is null and p.id in (select post_id from post_reports where resolved_at is null)")
        filter.title?.let { rows.containing(it, "p.title") }
        val column =
            when (sort.field) {
                PostSort.CREATED_AT -> "p.created_at"
            }
        return jdbc.page(COLUMNS, TABLE, rows, "$column ${sort.direction}, p.id ${sort.direction}", page, ::toSummary)
    }

    override fun lock(id: IdType): AdminPostPort.LockedPost? =
        jdbc
            .query(
                "select author_id, hidden_at, title, content from posts where id = :id and deleted_at is null for update",
                mapOf("id" to id),
            ) { rs, _ ->
                AdminPostPort.LockedPost(
                    authorId = rs.getString("author_id"),
                    hidden = rs.instant("hidden_at") != null,
                    title = rs.getString("title"),
                    content = rs.getString("content"),
                )
            }.firstOrNull()

    override fun setText(
        id: IdType,
        title: String,
        content: String,
    ) {
        jdbc.update(
            "update posts set title = :title, content = :content, updated_at = now() where id = :id",
            mapOf("id" to id, "title" to title, "content" to content),
        )
    }

    override fun setHidden(
        id: IdType,
        at: Instant?,
    ) {
        val values = MapSqlParameterSource("id", id).addValue("at", at?.toSqlTime(), Types.TIMESTAMP_WITH_TIMEZONE)
        jdbc.update("update posts set hidden_at = :at where id = :id", values)
    }

    private fun condition(status: PostStatus): String =
        when (status) {
            PostStatus.VISIBLE -> "p.deleted_at is null and p.hidden_at is null"
            PostStatus.HIDDEN -> "p.deleted_at is null and p.hidden_at is not null"
            PostStatus.DELETED -> "p.deleted_at is not null"
        }

    private fun toSummary(rs: ResultSet) =
        AdminPostSummary(
            id = rs.getString("id"),
            authorId = rs.getString("author_id"),
            authorNickname = rs.getString("nickname"),
            title = rs.getString("title"),
            createdAt = checkNotNull(rs.instant("created_at")),
            hiddenAt = rs.instant("hidden_at"),
            deletedAt = rs.instant("deleted_at"),
            openReports = rs.getLong("open_reports"),
        )

    private companion object {
        const val COLUMNS =
            "p.id, p.author_id, m.nickname, p.title, p.created_at, p.hidden_at, p.deleted_at, " +
                "case when p.deleted_at is null then (select count(*) from post_reports r " +
                "where r.post_id = p.id and r.resolved_at is null) else 0 end as open_reports"
        const val TABLE = "posts p left join member_profiles m on m.user_id = p.author_id and m.status = 'active'"
    }
}
