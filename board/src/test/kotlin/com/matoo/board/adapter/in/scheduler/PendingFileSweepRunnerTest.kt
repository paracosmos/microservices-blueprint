package com.matoo.board.adapter.`in`.scheduler

import com.matoo.board.application.model.FileInfo
import com.matoo.board.application.model.PresignCommand
import com.matoo.board.application.model.PresignResult
import com.matoo.board.application.port.`in`.FileUseCase
import com.matoo.board.infrastructure.storage.StorageProperties
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PendingFileSweepRunnerTest {
    private class Files(
        private val fail: Boolean,
    ) : FileUseCase {
        val swept = CountDownLatch(2)

        override suspend fun delete(
            userId: String,
            fileId: String,
        ) = false

        override suspend fun presign(
            userId: String,
            command: PresignCommand,
        ): PresignResult = error("unused")

        override suspend fun presignCallback(
            userId: String,
            fileId: String,
        ): FileInfo? = null

        override suspend fun sweepStalePending(now: Instant): Int {
            swept.countDown()
            check(!fail) { "store down" }
            // One removed, then nothing: the runner goes again once, then waits.
            return if (swept.count > 0) 1 else 0
        }
    }

    @Test
    fun `sweeps again at once after removing something, then waits until stopped`() {
        val files = Files(fail = false)
        val runner = PendingFileSweepRunner(files, StorageProperties(enabled = true))

        runner.start()
        assertTrue(files.swept.await(5, TimeUnit.SECONDS))
        assertTrue(runner.isRunning)
        runner.stop()
        assertFalse(runner.isRunning)
    }

    @Test
    fun `a failing sweep is logged and the runner keeps going`() {
        val files = Files(fail = true)
        val runner = PendingFileSweepRunner(files, StorageProperties(enabled = true))

        runner.start()
        assertTrue(runner.isRunning)
        runner.stop()
    }

    @Test
    fun `does nothing while storage is off`() {
        val files = Files(fail = false)
        val runner = PendingFileSweepRunner(files, StorageProperties(enabled = false))

        runner.start()

        assertFalse(runner.isRunning)
        assertEquals(2, files.swept.count)
    }
}
