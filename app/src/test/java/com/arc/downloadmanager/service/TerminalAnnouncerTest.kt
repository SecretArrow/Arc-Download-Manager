package com.arc.downloadmanager.service

import com.arc.downloadmanager.data.db.DownloadEntity
import com.arc.downloadmanager.domain.model.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TerminalAnnouncer diffs consecutive table snapshots: historical rows must stay silent
 * (this is the mass-duplicate-notification fix), real transitions must announce, and
 * deleted / un-terminalized rows must dismiss their notifications.
 */
class TerminalAnnouncerTest {
    private val startedAt = 1_000L

    private fun entity(
        id: String = "id-1",
        status: DownloadStatus,
        updatedAt: Long = 0L,
    ): DownloadEntity =
        DownloadEntity(
            id = id,
            url = "https://example.com/$id",
            filename = "file.bin",
            status = status,
            updatedAt = updatedAt,
        )

    @Test
    fun `history is never re-announced on observer start`() {
        val history =
            listOf(
                entity("a", DownloadStatus.COMPLETED, updatedAt = 500L),
                entity("b", DownloadStatus.FAILED, updatedAt = 600L),
                entity("c", DownloadStatus.CANCELED, updatedAt = 700L),
            )
        val events = TerminalAnnouncer.diff(emptyMap(), history, observerStartedAt = startedAt)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `in-flight completion transition announces`() {
        val previous = mapOf("a" to DownloadStatus.DOWNLOADING)
        val current = listOf(entity("a", DownloadStatus.COMPLETED, updatedAt = 2_000L))
        val events = TerminalAnnouncer.diff(previous, current, startedAt)
        assertEquals(listOf(TerminalAnnouncer.Event.Completed(current.single())), events)
    }

    @Test
    fun `in-flight failure transition announces`() {
        val previous = mapOf("a" to DownloadStatus.DOWNLOADING)
        val current = listOf(entity("a", DownloadStatus.FAILED, updatedAt = 2_000L))
        val events = TerminalAnnouncer.diff(previous, current, startedAt)
        assertEquals(listOf(TerminalAnnouncer.Event.Failed(current.single())), events)
    }

    @Test
    fun `staying terminal announces nothing`() {
        val previous = mapOf("a" to DownloadStatus.COMPLETED)
        val current = listOf(entity("a", DownloadStatus.COMPLETED, updatedAt = 2_000L))
        assertTrue(TerminalAnnouncer.diff(previous, current, startedAt).isEmpty())
    }

    @Test
    fun `row finished between observer lifetimes still announces`() {
        // Unknown before, but updated AFTER this observer started: the completion happened
        // while nobody was watching — announce it once.
        val current = listOf(entity("a", DownloadStatus.COMPLETED, updatedAt = startedAt + 1))
        val events = TerminalAnnouncer.diff(emptyMap(), current, startedAt)
        assertEquals(listOf(TerminalAnnouncer.Event.Completed(current.single())), events)
    }

    @Test
    fun `deleted terminal task dismisses its notification`() {
        val previous = mapOf("a" to DownloadStatus.COMPLETED)
        val events = TerminalAnnouncer.diff(previous, emptyList(), startedAt)
        assertEquals(listOf(TerminalAnnouncer.Event.Dismissed("a".hashCode())), events)
    }

    @Test
    fun `retrying a terminal task dismisses its notification`() {
        val previous = mapOf("a" to DownloadStatus.FAILED)
        val current = listOf(entity("a", DownloadStatus.QUEUED, updatedAt = 2_000L))
        val events = TerminalAnnouncer.diff(previous, current, startedAt)
        assertEquals(listOf(TerminalAnnouncer.Event.Dismissed("a".hashCode())), events)
    }

    @Test
    fun `canceling a failed task dismisses but never announces canceled`() {
        val previous = mapOf("a" to DownloadStatus.FAILED)
        val current = listOf(entity("a", DownloadStatus.CANCELED, updatedAt = 2_000L))
        val events = TerminalAnnouncer.diff(previous, current, startedAt)
        assertEquals(listOf(TerminalAnnouncer.Event.Dismissed("a".hashCode())), events)
    }

    @Test
    fun `conflict resolution publishing completion announces`() {
        // CONFLICT -> COMPLETED when the user picks "overwrite"/"keep a copy".
        val previous = mapOf("a" to DownloadStatus.CONFLICT)
        val current = listOf(entity("a", DownloadStatus.COMPLETED, updatedAt = 2_000L))
        val events = TerminalAnnouncer.diff(previous, current, startedAt)
        assertEquals(1, events.size)
        assertTrue(events.single() is TerminalAnnouncer.Event.Completed)
    }

    @Test
    fun `active rows are never dismissed`() {
        val previous = mapOf("a" to DownloadStatus.DOWNLOADING)
        val current = listOf(entity("a", DownloadStatus.PAUSED, updatedAt = 2_000L))
        assertTrue(TerminalAnnouncer.diff(previous, current, startedAt).isEmpty())
    }
}
