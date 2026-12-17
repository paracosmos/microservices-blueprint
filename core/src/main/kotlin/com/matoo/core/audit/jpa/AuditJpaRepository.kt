package com.matoo.core.audit.jpa

import org.springframework.data.jpa.repository.JpaRepository

interface AuditJpaRepository : JpaRepository<AdminAuditEntity, String>
