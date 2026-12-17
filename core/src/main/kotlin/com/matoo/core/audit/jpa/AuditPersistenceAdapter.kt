package com.matoo.core.audit.jpa

import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.AuditPort
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SqlFilter
import com.matoo.core.support.query.instant
import com.matoo.core.support.query.page
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import tools.jackson.core.type.TypeReference
import tools.jackson.module.kotlin.jacksonObjectMapper

/** The audit table of the service's own database; register it and the entity with [AuditJpa]. */
class AuditPersistenceAdapter(
    private val repository: AuditJpaRepository,
    private val jdbc: NamedParameterJdbcTemplate,
) : AuditPort {
    override fun append(entry: AuditEntry) {
        repository.saveAndFlush(
            AdminAuditEntity(
                id = entry.id,
                actorId = entry.actorId,
                action = entry.action,
                targetType = entry.targetType,
                targetId = entry.targetId,
                detail = json.writeValueAsString(entry.detail),
                createdAt = entry.createdAt,
            ),
        )
    }

    override fun find(
        filter: AuditFilter,
        page: PageQuery,
    ): Page<AuditEntry> {
        val rows = SqlFilter().within("created_at", filter.period)
        filter.actorId?.let { rows.and("actor_id = :actorId", "actorId" to it) }
        filter.targetId?.let { rows.and("target_id = :targetId", "targetId" to it) }
        filter.action?.let { rows.and("action = :action", "action" to it) }
        return jdbc.page(
            columns = "id, actor_id, action, target_id, detail, created_at",
            table = "admin_audit_log",
            filter = rows,
            order = "created_at desc, id desc",
            page = page,
        ) {
            AuditEntry(
                id = it.getString("id"),
                actorId = it.getString("actor_id"),
                action = it.getString("action"),
                targetId = it.getString("target_id"),
                detail = json.readValue(it.getString("detail"), detailType),
                createdAt = checkNotNull(it.instant("created_at")),
            )
        }
    }

    private companion object {
        val json = jacksonObjectMapper()
        val detailType = object : TypeReference<Map<String, Any?>>() {}
    }
}
