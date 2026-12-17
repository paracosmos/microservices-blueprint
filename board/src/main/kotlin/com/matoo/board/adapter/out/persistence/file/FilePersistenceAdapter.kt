package com.matoo.board.adapter.out.persistence.file

import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileQueryPort
import com.matoo.board.domain.model.File
import com.matoo.core.constant.IdType
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class FilePersistenceAdapter(
    private val fileJpaRepository: FileJpaRepository,
    private val fileMapper: FileMapper,
) : FileCommandPort,
    FileQueryPort {
    override fun save(data: File): File {
        val entity = fileMapper.toEntity(data)
        val saved = fileJpaRepository.save(entity)
        return fileMapper.toDomain(saved)
    }

    override fun deleteById(
        id: IdType,
        uploadableSince: Instant,
    ): Boolean = fileJpaRepository.softDeleteById(id, uploadableSince) > 0

    override fun claimPending(id: IdType): Boolean =
        fileJpaRepository.softDeletePendingById(id) > 0 || fileJpaRepository.countPendingIncludingDeleted(id) > 0

    override fun purge(id: IdType): Boolean = fileJpaRepository.purgeDeletedPending(id) > 0

    override fun markUploaded(
        fileId: String,
        userId: String,
    ): Boolean = fileJpaRepository.activate(fileId, userId) > 0

    override fun findStalePending(
        before: Instant,
        limit: Int,
    ): List<File> =
        fileJpaRepository
            .findStalePendingIncludingDeleted(before, limit)
            .map { fileMapper.toDomain(it) }

    override fun findById(id: IdType): File? {
        val file = fileJpaRepository.findByIdOrNull(id)?.let { fileMapper.toDomain(it) }
        return file
    }
}
