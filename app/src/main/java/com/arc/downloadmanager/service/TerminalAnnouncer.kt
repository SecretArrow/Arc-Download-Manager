package com.arc.downloadmanager.service

import com.arc.downloadmanager.data.db.DownloadEntity
import com.arc.downloadmanager.domain.model.DownloadStatus

/**
 * Pure decision logic for download terminal notifications.
 *
 * The table is re-observed from scratch on every emission and after every process/service
 * restart, so deciding "what deserves a notification" by looking at a single row (the old
 * approach) re-announced every historical COMPLETED/FAILED task each time the observer came
 * back — a burst of duplicate notifications the moment a new download started. This object
 * instead diffs two consecutive table snapshots and only reports rows that actually
 * *transitioned* into a terminal state while the observer was watching.
 */
object TerminalAnnouncer {
    sealed interface Event {
        data class Completed(val entity: DownloadEntity) : Event

        data class Failed(val entity: DownloadEntity) : Event

        /** The row's notification (if any) must be dismissed: deleted, or left its terminal state. */
        data class Dismissed(val notificationId: Int) : Event
    }

    fun diff(
        previous: Map<String, DownloadStatus>,
        current: List<DownloadEntity>,
        observerStartedAt: Long,
    ): List<Event> {
        val events = mutableListOf<Event>()
        val currentIds = HashSet<String>(current.size)
        for (entity in current) {
            currentIds += entity.id
            val status = entity.status
            val was = previous[entity.id]
            val terminalNow = status == DownloadStatus.COMPLETED || status == DownloadStatus.FAILED
            if (terminalNow) {
                // Announce only real transitions into the terminal state:
                //  - previously observed in a NON-terminal state (the normal in-flight case), or
                //  - never seen before AND finished after this observer started (covers the race
                //    where the row reached its terminal state between two observer lifetimes).
                // Rows that were already finished before the observer existed stay silent, so a
                // service restart can never replay history as notifications.
                val transitioned = was != null && !was.isTerminal
                val finishedUnderWatch = was == null && entity.updatedAt >= observerStartedAt
                if (transitioned || finishedUnderWatch) {
                    events +=
                        if (status == DownloadStatus.COMPLETED) {
                            Event.Completed(entity)
                        } else {
                            Event.Failed(entity)
                        }
                }
            } else if (was != null && was.isTerminal) {
                // Retry / restart / conflict-resolve left the terminal state:
                // dismiss the old completion/failure notification.
                events += Event.Dismissed(entity.id.hashCode())
            }
        }
        for ((id, was) in previous) {
            if (id !in currentIds && was.isTerminal) {
                // Task deleted (or "clear finished") while its notification was still showing.
                events += Event.Dismissed(id.hashCode())
            }
        }
        return events
    }
}
