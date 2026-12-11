package com.arc.downloadmanager.service

import com.arc.downloadmanager.data.settings.SettingsRepository
import com.arc.downloadmanager.engine.store.DownloadStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Posts (and dismisses) per-task completion/failure notifications.
 *
 * Deliberately independent of [DownloadService]: the service starts and stops itself as the
 * active queue empties, and each restart used to re-announce the whole terminal history. This
 * announcer lives for the whole process instead, diffs consecutive snapshots via
 * [TerminalAnnouncer], and honors the user's notification settings at emission time
 * (the settings flow is combined in, so a just-flipped toggle can never race a post).
 */
@Singleton
class DownloadAnnouncer
    @Inject
    constructor(
        private val store: DownloadStore,
        private val settingsRepository: SettingsRepository,
        private val notifications: NotificationHelper,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val started = AtomicBoolean(false)

        fun start() {
            if (!started.compareAndSet(false, true)) return
            scope.launch {
                var previous: Map<String, com.arc.downloadmanager.domain.model.DownloadStatus> = emptyMap()
                val observerStartedAt = System.currentTimeMillis()
                combine(store.observeAll(), settingsRepository.settings) { all, settings -> all to settings }
                    .collect { (all, settings) ->
                        for (event in TerminalAnnouncer.diff(previous, all, observerStartedAt)) {
                            when (event) {
                                is TerminalAnnouncer.Event.Completed ->
                                    if (settings.notifyCompletion) notifications.postCompleted(event.entity)
                                is TerminalAnnouncer.Event.Failed ->
                                    if (settings.notifyFailure) notifications.postFailed(event.entity)
                                is TerminalAnnouncer.Event.Dismissed ->
                                    notifications.cancelStatus(event.notificationId)
                            }
                        }
                        previous = all.associate { it.id to it.status }
                    }
            }
        }

        fun stop() {
            scope.cancel()
            started.set(false)
        }
    }
