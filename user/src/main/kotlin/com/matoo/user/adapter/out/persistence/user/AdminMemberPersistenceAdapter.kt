package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.constant.IdType
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.query.SqlFilter
import com.matoo.core.support.query.instant
import com.matoo.core.support.query.page
import com.matoo.core.support.query.toSqlTime
import com.matoo.user.application.model.AdminMember
import com.matoo.user.application.model.MemberFilter
import com.matoo.user.application.model.MemberSort
import com.matoo.user.application.model.MemberStatus
import com.matoo.user.application.port.out.AdminMemberPort
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Types
import java.time.Instant

/** Native SQL: the entity's @SQLRestriction hides withdrawn members. */
@Repository
class AdminMemberPersistenceAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : AdminMemberPort {
    override fun find(id: IdType): AdminMember? =
        jdbc.query("select $COLUMNS from users where id = :id", mapOf("id" to id)) { rs, _ -> toMember(rs) }.firstOrNull()

    override fun search(
        filter: MemberFilter,
        page: PageQuery,
        sort: Sort<MemberSort>,
    ): Page<AdminMember> {
        val rows = SqlFilter().within("created_at", filter.period)
        filter.text?.let { rows.containing(it, "email", "nickname") }
        filter.status?.let { rows.and(condition(it)) }
        filter.role?.let { rows.and("role = :role", "role" to it) }
        val column =
            when (sort.field) {
                MemberSort.CREATED_AT -> "created_at"
            }
        return jdbc.page(COLUMNS, "users", rows, "$column ${sort.direction}, id ${sort.direction}", page, ::toMember)
    }

    // In id order, like every other change of several members, so two changes cannot deadlock.
    override fun lock(ids: Set<IdType>): List<AdminMember> =
        jdbc.query("select $COLUMNS from users where id in (:ids) order by id for update", mapOf("ids" to ids)) { rs, _ -> toMember(rs) }

    override fun setSuspended(
        id: IdType,
        at: Instant?,
    ) {
        val values =
            MapSqlParameterSource("id", id)
                .addValue("at", at?.toSqlTime(), Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("now", Instant.now().toSqlTime())
        jdbc.update("update users set suspended_at = :at, updated_at = :now where id = :id", values)
    }

    private fun condition(status: MemberStatus): String =
        when (status) {
            MemberStatus.ACTIVE -> "deleted_at is null and suspended_at is null"
            MemberStatus.SUSPENDED -> "deleted_at is null and suspended_at is not null"
            MemberStatus.WITHDRAWN -> "deleted_at is not null"
        }

    private fun toMember(rs: ResultSet) =
        AdminMember(
            id = rs.getString("id"),
            email = rs.getString("email"),
            nickname = rs.getString("nickname"),
            role = rs.getString("role"),
            emailVerified = rs.instant("email_verified_at") != null,
            createdAt = checkNotNull(rs.instant("created_at")),
            suspendedAt = rs.instant("suspended_at"),
            withdrawnAt = rs.instant("deleted_at"),
        )

    private companion object {
        const val COLUMNS = "id, email, nickname, role, email_verified_at, created_at, suspended_at, deleted_at"
    }
}
