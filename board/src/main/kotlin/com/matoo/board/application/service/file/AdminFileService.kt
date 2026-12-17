package com.matoo.board.application.service.file

import com.matoo.board.application.model.AdminFile
import com.matoo.board.application.model.FileFilter
import com.matoo.board.application.model.FileSort
import com.matoo.board.application.model.FileState
import com.matoo.board.application.port.`in`.AdminFileUseCase
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.file.AdminFilePort
import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.application.port.out.requireActive
import com.matoo.board.domain.model.File
import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditPort
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.stereotype.Service
import java.time.Instant

@Service
class AdminFileService(
    private val adminFilePort: AdminFilePort,
    private val fileCommandPort: FileCommandPort,
    private val storagePort: FileStoragePort,
    private val memberPort: MemberPort,
    private val auditPort: AuditPort,
    private val txExecutor: TxExecutor,
) : AdminFileUseCase {
    override suspend fun search(
        adminId: String,
        filter: FileFilter,
        page: PageQuery,
        sort: Sort<FileSort>,
    ): Page<AdminFile> {
        memberPort.requireActive(adminId)
        val found = txExecutor.readTx { adminFilePort.search(filter, page, sort) }
        return found.copy(items = found.items.map(::withUrl))
    }

    private fun withUrl(file: AdminFile): AdminFile =
        if (storagePort.enabled && file.state != FileState.DELETED) file.copy(url = storagePort.publicUrl(file.storageKey)) else file

    override suspend fun remove(
        adminId: String,
        fileId: String,
    ) {
        memberPort.requireActive(adminId)
        val file = txExecutor.readTx { adminFilePort.find(fileId) }?.takeIf { it.state != FileState.DELETED || it.pending }.orNotFound()
        // The object first: a failure leaves the row for a retry, and deleting a missing object is no error.
        storagePort.delete(file.storageKey)
        if (file.state == FileState.DELETED) return
        txExecutor.tx {
            if (fileCommandPort.deleteById(fileId, File.uploadableSince(Instant.now()))) {
                auditPort.append(AuditEntry(adminId, "file.delete", fileId, mapOf("ownerId" to file.ownerId)))
            }
        }
    }
}
