package com.arc.downloadmanager

import com.arc.downloadmanager.domain.model.DownloadStatus
import com.arc.downloadmanager.engine.TaskEditPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for the pure task-edit rules (Edit-task feature). */
class TaskEditPolicyTest {
    private val url = "https://example.test/file.zip"

    @Test
    fun `same URL and filename is allowed without resetting progress`() {
        val verdict =
            TaskEditPolicy.evaluate(
                DownloadStatus.PAUSED,
                oldUrl = url,
                oldSegments = 4,
                fields = TaskEditPolicy.Fields(url = url, filename = "file.zip"),
            )
        assertTrue(verdict is TaskEditPolicy.Verdict.Allowed)
        assertFalse((verdict as TaskEditPolicy.Verdict.Allowed).resetProgress)
    }

    @Test
    fun `URL change is allowed but resets progress`() {
        val verdict =
            TaskEditPolicy.evaluate(
                DownloadStatus.PAUSED,
                oldUrl = url,
                oldSegments = 4,
                fields = TaskEditPolicy.Fields(url = "https://example.test/other.iso", filename = "file.zip"),
            )
        assertEquals(TaskEditPolicy.Verdict.Allowed(resetProgress = true), verdict)
    }

    @Test
    fun `filename alone is editable while the task is running`() {
        DownloadStatus.entries
            .filter { it.isActive }
            .forEach { status ->
                val verdict =
                    TaskEditPolicy.evaluate(
                        status,
                        oldUrl = url,
                        oldSegments = 4,
                        fields = TaskEditPolicy.Fields(filename = "renamed.zip"),
                    )
                assertTrue("expected Allowed for $status", verdict is TaskEditPolicy.Verdict.Allowed)
            }
    }

    @Test
    fun `URL or segment changes are rejected while the task is running`() {
        DownloadStatus.entries
            .filter { it.isActive }
            .forEach { status ->
                assertEquals(
                    TaskEditPolicy.Verdict.Rejected(TaskEditPolicy.Reason.ACTIVE),
                    TaskEditPolicy.evaluate(status, url, 4, TaskEditPolicy.Fields(url = "https://example.test/other.zip", filename = "file.zip")),
                )
                assertEquals(
                    TaskEditPolicy.Verdict.Rejected(TaskEditPolicy.Reason.ACTIVE),
                    TaskEditPolicy.evaluate(status, url, 4, TaskEditPolicy.Fields(filename = "file.zip", segmentsPlanned = 8)),
                )
            }
    }

    @Test
    fun `resubmitting the same segments while active is not treated as an edit`() {
        // The Edit sheet submits the current (disabled) segment value while running —
        // a no-op value must not trip the ACTIVE rejection.
        val verdict =
            TaskEditPolicy.evaluate(
                DownloadStatus.DOWNLOADING,
                oldUrl = url,
                oldSegments = 4,
                fields = TaskEditPolicy.Fields(filename = "renamed.zip", segmentsPlanned = 4),
            )
        assertTrue(verdict is TaskEditPolicy.Verdict.Allowed)
    }

    @Test
    fun `completed tasks are rejected`() {
        val verdict =
            TaskEditPolicy.evaluate(
                DownloadStatus.COMPLETED,
                oldUrl = url,
                oldSegments = 4,
                fields = TaskEditPolicy.Fields(url = url, filename = "file.zip"),
            )
        assertEquals(TaskEditPolicy.Verdict.Rejected(TaskEditPolicy.Reason.COMPLETED), verdict)
    }

    @Test
    fun `unsupported scheme is rejected`() {
        val verdict =
            TaskEditPolicy.evaluate(
                DownloadStatus.PAUSED,
                oldUrl = url,
                oldSegments = 4,
                fields = TaskEditPolicy.Fields(url = "rtsp://stream.example.com/live", filename = "file.zip"),
            )
        assertEquals(TaskEditPolicy.Verdict.Rejected(TaskEditPolicy.Reason.INVALID_URL), verdict)
    }

    @Test
    fun `magnet url is a valid edit target`() {
        // magnet became a supported scheme in v1.7.0 (BitTorrent engine).
        val verdict =
            TaskEditPolicy.evaluate(
                DownloadStatus.PAUSED,
                oldUrl = url,
                oldSegments = 4,
                fields = TaskEditPolicy.Fields(url = "magnet:?xt=urn:btih:xyz", filename = "file.zip"),
            )
        assertEquals(TaskEditPolicy.Verdict.Allowed(resetProgress = true), verdict)
    }

    @Test
    fun `blank url or filename is rejected`() {
        assertEquals(
            TaskEditPolicy.Verdict.Rejected(TaskEditPolicy.Reason.INVALID_URL),
            TaskEditPolicy.evaluate(DownloadStatus.PAUSED, url, 4, TaskEditPolicy.Fields(url = "   ", filename = "file.zip")),
        )
        assertEquals(
            TaskEditPolicy.Verdict.Rejected(TaskEditPolicy.Reason.INVALID_FILENAME),
            TaskEditPolicy.evaluate(DownloadStatus.PAUSED, url, 4, TaskEditPolicy.Fields(filename = "  ")),
        )
    }

    @Test
    fun `all supported protocols pass URL validation`() {
        listOf(
            "https://example.test/f.zip",
            "http://example.test/f.zip",
            "ftp://ftp.example.test/f.zip",
            "ftps://ftp.example.test/f.zip",
            "sftp://sftp.example.test/f.zip",
            "content://media/external/downloads/42",
        ).forEach { supported ->
            val verdict =
                TaskEditPolicy.evaluate(
                    DownloadStatus.PAUSED,
                    oldUrl = url,
                    oldSegments = 4,
                    fields = TaskEditPolicy.Fields(url = supported, filename = "f.zip"),
                )
            assertTrue("expected Allowed for $supported", verdict is TaskEditPolicy.Verdict.Allowed)
        }
    }

    @Test
    fun `terminal-but-resumable statuses allow editing`() {
        listOf(DownloadStatus.FAILED, DownloadStatus.CANCELED, DownloadStatus.AUTH_REQUIRED, DownloadStatus.QUEUED).forEach { status ->
            val verdict =
                TaskEditPolicy.evaluate(
                    status,
                    oldUrl = url,
                    oldSegments = 4,
                    fields = TaskEditPolicy.Fields(url = url, filename = "renamed.zip"),
                )
            assertTrue("expected Allowed for $status", verdict is TaskEditPolicy.Verdict.Allowed)
        }
    }

    @Test
    fun `segment change on a stopped task is allowed and keeps partial data semantics`() {
        // The engine wipes stale parts itself when the plan changes on next start; the
        // policy only needs to allow it (resetProgress stays URL-driven).
        val verdict =
            TaskEditPolicy.evaluate(
                DownloadStatus.PAUSED,
                oldUrl = url,
                oldSegments = 4,
                fields = TaskEditPolicy.Fields(segmentsPlanned = 8),
            )
        assertEquals(TaskEditPolicy.Verdict.Allowed(resetProgress = false), verdict)
    }
}
