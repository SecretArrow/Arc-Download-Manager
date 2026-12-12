package com.arc.downloadmanager.engine

import com.arc.downloadmanager.data.db.DownloadEntity
import com.arc.downloadmanager.data.settings.EngineSettings
import com.arc.downloadmanager.domain.model.ConflictAction
import com.arc.downloadmanager.domain.model.DownloadStatus
import com.arc.downloadmanager.domain.model.Priority
import com.arc.downloadmanager.domain.model.TaskWifiPolicy
import com.arc.downloadmanager.engine.store.DownloadStore
import com.arc.downloadmanager.engine.torrent.TorrentEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Central download orchestrator: owns scheduling, concurrency limits, pause/cancel control
 * channels, adaptive parallelism and recovery. Persists everything through [DownloadStore].
 */
@Singleton
class DownloadEngine
    @Inject
    constructor(
        private val store: DownloadStore,
        baseClient: OkHttpClient,
        private val storage: TaskStorage,
        private val settingsRepository: EngineSettingsSource,
        private val networkMonitor: ConnectivityView,
        private val cookieProvider: CookieProvider,
        private val speedLimitHolder: SpeedLimitHolder,
        torrentEngine: TorrentEngine,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val taskRunner =
            TaskRunner(
                store = store,
                baseClient = baseClient,
                storage = storage,
                networkMonitor = networkMonitor,
                cookieProvider = cookieProvider,
                speedLimitHolder = speedLimitHolder,
                torrentEngine = torrentEngine,
            )

        private val running = ConcurrentHashMap<String, kotlinx.coroutines.Job>()
        private val controls = ConcurrentHashMap<String, TaskControl>()
        private val scheduleMutex = Mutex()
        private val retryNotBefore = ConcurrentHashMap<String, Long>()
        private val throttledHostsUntil = ConcurrentHashMap<String, Long>()

        private val started = MutableStateFlow(false)

        /** Emits the engine's liveness so the UI/service can react. */
        val isStarted: Flow<Boolean> = started

        fun start() {
            if (!started.compareAndSet(expect = false, update = true)) return
            scope.launch {
                // Re-read live connectivity first: a stale cached state at process start must not
                // strand fresh tasks in WAITING_NETWORK until the user toggles Wi-Fi.
                networkMonitor.refreshNow()
                // Recover tasks interrupted by process death.
                recoverInterruptedTasks()
                schedule()
            }
            scope.launch {
                // Ticker: re-reads connectivity (self-healing), retries queued tasks after backoff,
                // waits out rate limits, retry cool-downs and network loss.
                while (true) {
                    delay(TICKER_INTERVAL_MS)
                    networkMonitor.refreshNow()
                    if (!networkMonitor.isOnline.value) continue
                    wakeWaitingTasks()
                    schedule()
                }
            }
            scope.launch {
                networkMonitor.isOnline.collect { online ->
                    if (online) {
                        wakeWaitingTasks()
                        schedule()
                    }
                }
            }
            scope.launch {
                // Per-network speed limits: metered networks (platform-reported — cellular or a
                // billed Wi-Fi hotspot) use the cellular limit when one is set, otherwise the
                // all-networks limit applies. Published through the holder so RUNNING transfers
                // pick it up on their next throttle check — no restart needed.
                combine(settingsRepository.settings, networkMonitor.isMetered) { s, metered ->
                    if (metered) s.cellularLimitKBps.takeIf { it > 0 } ?: s.bandwidthLimitKBps else s.bandwidthLimitKBps
                }.collect { speedLimitHolder.limitKBps = it }
            }
            scope.launch {
                // Global Wi-Fi-only changes apply to RUNNING tasks too (not just queued ones):
                // every live control re-resolves its requirement, and a task whose network
                // suddenly violates it parks itself within one flush interval.
                settingsRepository.settings.collect { s ->
                    controls.values.forEach { control ->
                        control.wifiOnlyRequired =
                            TaskWifiPolicyResolver.requiresWifi(control.wifiPolicy, control.legacyWifiOnly, s.wifiOnly)
                    }
                }
            }
        }

        /** Public API ---------------------------------------------------------------- */

        suspend fun enqueue(entity: DownloadEntity): String {
            store.insert(entity)
            schedule()
            return entity.id
        }

        fun pause(id: String) {
            val control = controls[id]
            if (control != null) {
                control.pauseRequested = true
                scope.launch { store.updateStatus(id, DownloadStatus.PAUSING) }
            } else {
                scope.launch {
                    val entity = store.getById(id) ?: return@launch
                    if (entity.status.isRunningCandidate || entity.status.isActive) {
                        store.updateStatus(id, DownloadStatus.PAUSED)
                    }
                }
            }
        }

        fun resume(id: String) {
            scope.launch {
                val entity = store.getById(id) ?: return@launch
                val resumable =
                    entity.status in
                        listOf(
                            DownloadStatus.PAUSED,
                            DownloadStatus.FAILED,
                            DownloadStatus.AUTH_REQUIRED,
                            DownloadStatus.CANCELED,
                            DownloadStatus.WAITING_NETWORK,
                            DownloadStatus.WAITING_STORAGE,
                            DownloadStatus.WAITING_SCHEDULED,
                        )
                if (resumable) {
                    store.updateStatus(id, DownloadStatus.QUEUED, null, null)
                    schedule()
                }
            }
        }

        fun cancel(id: String) {
            val control = controls[id]
            if (control != null) control.cancelRequested = true
            scope.launch {
                val entity = store.getById(id) ?: return@launch
                if (entity.status.isTerminal && entity.status != DownloadStatus.CANCELED) return@launch
                storage.cleanup(id)
                store.deleteSegments(id)
                // A CONFLICT-parked task keeps its finished payload in the staging area;
                // canceling means discarding it too.
                if (entity.status == DownloadStatus.CONFLICT) {
                    storage.findStagedFile(id)?.delete()
                }
                store.updateStatus(id, DownloadStatus.CANCELED, DownloadError.CANCELED.name, null)
            }
        }

        /**
         * Applies the user's decision for a filename collision (task parked in CONFLICT).
         * OVERWRITE replaces the old artifact, RENAME_NEW keeps it and saves a fresh copy,
         * RENAME_OLD renames the old artifact away first, DISCARD drops the download.
         */
        fun resolveConflict(
            id: String,
            action: ConflictAction,
        ) {
            scope.launch {
                val entity = store.getById(id) ?: return@launch
                if (entity.status != DownloadStatus.CONFLICT) return@launch
                when (action) {
                    ConflictAction.DISCARD -> {
                        storage.cleanup(id)
                        storage.findStagedFile(id)?.delete()
                        store.deleteSegments(id)
                        store.updateStatus(id, DownloadStatus.CANCELED, DownloadError.CANCELED.name, null)
                    }
                    ConflictAction.OVERWRITE -> taskRunner.publishStaged(id, settingsRepository.snapshot(), overwrite = true)
                    ConflictAction.RENAME_NEW -> taskRunner.publishStaged(id, settingsRepository.snapshot(), overwrite = false)
                    ConflictAction.RENAME_OLD -> {
                        // Move the old artifact out of the way first; if the rename fails
                        // (provider quirk), the publish step still never destroys it — it
                        // falls back to a fresh "name (1).ext" copy.
                        storage.renameExisting(entity)
                        taskRunner.publishStaged(id, settingsRepository.snapshot(), overwrite = false)
                    }
                }
            }
        }

        fun retry(id: String) {
            scope.launch {
                store.getById(id) ?: return@launch
                store.resetForRetry(id)
                retryNotBefore.remove(id)
                schedule()
            }
        }

        /** Restarts a task from scratch, discarding all partial data. */
        fun restart(id: String) {
            scope.launch {
                val entity = store.getById(id) ?: return@launch
                if (running.containsKey(id)) controls[id]?.cancelRequested = true
                storage.cleanup(id)
                store.deleteSegments(id)
                store.update(
                    entity.copy(
                        downloadedBytes = 0L,
                        status = DownloadStatus.QUEUED,
                        errorCode = null,
                        errorMessage = null,
                        retryCount = 0,
                        resumable = false,
                        // finalUri is deliberately KEPT: it points at the task's own previous
                        // artifact, telling the finalize step that a restart replaces its own
                        // bytes instead of forking a "(1)" copy or parking in CONFLICT.
                        completedAt = null,
                    ),
                )
                store.updateProgress(id, 0L, entity.totalBytes)
                schedule()
            }
        }

        fun pauseAll() {
            scope.launch {
                store.running().forEach { pause(it.id) }
                store.pending().forEach { store.updateStatus(it.id, DownloadStatus.PAUSED) }
            }
        }

        /**
         * Archives (or restores) tasks in bulk. Archiving an active task pauses it first;
         * archived tasks never auto-resume and stay hidden from the queue until restored.
         */
        fun archive(
            ids: List<String>,
            archived: Boolean,
        ) {
            if (ids.isEmpty()) return
            scope.launch {
                if (archived) {
                    ids.forEach { id ->
                        val control = controls[id]
                        if (control != null) {
                            control.pauseRequested = true
                            store.updateStatus(id, DownloadStatus.PAUSED)
                        }
                    }
                }
                store.setArchived(ids, if (archived) System.currentTimeMillis() else null)
            }
        }

        /**
         * Applies an Edit-task save: URL, filename, Wi-Fi policy, segment plan and/or priority.
         *
         * URL and segment-count changes require a fully stopped task (partial data is discarded
         * on a URL change). Filename, Wi-Fi policy and priority are safe at any time — a running
         * task adopts the new Wi-Fi policy within one flush interval and parks itself in
         * WAITING_NETWORK/WIFI_REQUIRED when the current network violates it; a relaxed policy
         * on a parked task wakes it immediately instead of waiting for the 15 s ticker.
         */
        suspend fun updateTask(
            id: String,
            url: String? = null,
            filename: String? = null,
            wifiPolicy: TaskWifiPolicy = TaskWifiPolicy.INHERIT,
            segmentsPlanned: Int = 0,
            priority: Priority = Priority.NORMAL,
        ): Boolean {
            val entity = store.getById(id) ?: return false
            val fields =
                TaskEditPolicy.Fields(
                    url = url?.trim()?.takeIf { it.isNotEmpty() },
                    filename = filename?.trim()?.takeIf { it.isNotEmpty() },
                    segmentsPlanned = segmentsPlanned,
                )
            val verdict = TaskEditPolicy.evaluate(entity.status, entity.url, entity.segmentsPlanned, fields)
            if (verdict !is TaskEditPolicy.Verdict.Allowed) return false
            // URL/segment edits additionally wait for any winding-down runner coroutine to
            // fully stop, so it can never write part files for the old source afterwards.
            val touchedRestartFields =
                (fields.url != null && fields.url != entity.url) ||
                    (fields.segmentsPlanned != null && fields.segmentsPlanned != entity.segmentsPlanned)
            if (touchedRestartFields && running.containsKey(id)) return false

            val settings = settingsRepository.snapshot()
            val newFilename = fields.filename?.let { FilenameDetector.sanitize(it) } ?: entity.filename
            // Once the user renames a task, server-provided names (Content-Disposition) must
            // never silently revert it on a later attempt.
            val pinned = entity.filenamePinned || (fields.filename != null && newFilename != entity.filename)
            val newPolicy = if (wifiPolicy == TaskWifiPolicy.INHERIT) null else wifiPolicy

            store.updateOptions(
                id = id,
                url = fields.url ?: entity.url,
                filename = newFilename,
                wifiPolicy = newPolicy,
                filenamePinned = pinned,
                segmentsPlanned = fields.segmentsPlanned ?: entity.segmentsPlanned,
                priority = priority,
            )
            if (verdict.resetProgress) {
                storage.cleanup(id)
                store.deleteSegments(id)
                storage.findStagedFile(id)?.delete()
                val current = store.getById(id) ?: return true
                store.update(
                    current.copy(
                        downloadedBytes = 0L,
                        resumable = false,
                        acceptRanges = false,
                        eTag = null,
                        lastModified = null,
                        finalUrl = null,
                        errorCode = null,
                        errorMessage = null,
                        // A CONFLICT row must not survive a URL change: its staged bytes belong
                        // to the old source and are gone — requeue instead of offering a
                        // "publish" that no longer has anything to publish.
                        status = if (current.status == DownloadStatus.CONFLICT) DownloadStatus.QUEUED else current.status,
                    ),
                )
                store.updateProgress(id, 0L, current.totalBytes)
            }

            // Live enforcement: a running task adopts the new policy within one flush
            // interval; relaxing it on a parked task wakes it right away.
            val control = controls[id]
            if (control != null) {
                control.wifiPolicy = newPolicy
                control.legacyWifiOnly = false
                control.wifiOnlyRequired = TaskWifiPolicyResolver.requiresWifi(newPolicy, false, settings.wifiOnly)
            } else {
                wakeWaitingTasks()
                schedule()
            }
            return true
        }

        /** Bulk delete of any tasks, optionally removing their finalized files too. */
        suspend fun deleteMany(
            ids: List<String>,
            deleteFiles: Boolean,
        ) {
            ids.forEach { id -> delete(id, deleteFiles) }
        }

        /** Removes all visible finished (COMPLETED/CANCELED) tasks; returns the removed count. */
        suspend fun clearFinished(): Int {
            val doomed =
                store.getAllNow().filter {
                    (it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.CANCELED) && it.archivedAt == null
                }
            doomed.forEach { entity ->
                storage.cleanup(entity.id)
                store.deleteSegments(entity.id)
                store.delete(entity.id)
            }
            return doomed.size
        }

        /** Cancels every active and pending task. */
        fun cancelAll() {
            scope.launch {
                store.getAllNow()
                    .filter { !it.status.isTerminal }
                    .forEach { cancel(it.id) }
            }
        }

        fun resumeAll() {
            scope.launch {
                store.getAllNow()
                    .filter {
                        it.archivedAt == null &&
                            (
                                it.status == DownloadStatus.PAUSED ||
                                    it.status == DownloadStatus.FAILED ||
                                    it.status == DownloadStatus.AUTH_REQUIRED ||
                                    it.status == DownloadStatus.CANCELED ||
                                    it.status == DownloadStatus.WAITING_NETWORK ||
                                    it.status == DownloadStatus.WAITING_STORAGE ||
                                    it.status == DownloadStatus.WAITING_SCHEDULED
                            )
                    }
                    .forEach { resume(it.id) }
            }
        }

        suspend fun delete(
            id: String,
            deleteFile: Boolean,
        ) {
            cancel(id)
            val entity = store.getById(id)
            if (deleteFile && entity?.finalUri != null) {
                storage.deleteFinal(entity.finalUri)
            }
            store.delete(id)
        }

        fun schedule() {
            scope.launch { pump() }
        }

        /** Runs recovery (reconcile temp data, requeue interrupted tasks) then schedules. */
        fun recover() {
            scope.launch {
                recoverInterruptedTasks()
                schedule()
            }
        }

        /** Adaptive parallelism: reduces connections for hosts that throttled us recently. */
        fun segmentCapFor(host: String): Int {
            val until = throttledHostsUntil[host] ?: return 16
            return if (System.currentTimeMillis() < until) MIN_THROTTLED_SEGMENTS else 16
        }

        fun noteThrottled(
            host: String,
            retryAfterMs: Long,
        ) {
            throttledHostsUntil[host] = System.currentTimeMillis() + retryAfterMs
        }

        fun isRunning(id: String): Boolean = running.containsKey(id)

        /** Internals ------------------------------------------------------------------ */

        private suspend fun pump() {
            val settings = settingsRepository.snapshot()
            scheduleMutex.withLock {
                val capacity = settings.maxConcurrentFiles - running.size
                if (capacity <= 0) return
                val candidates =
                    store.pending()
                        .filter { !running.containsKey(it.id) }
                        .sortedWith(compareByDescending<DownloadEntity> { it.priority.value }.thenBy { it.createdAt })
                for (task in candidates) {
                    if (running.size >= settings.maxConcurrentFiles) break
                    val notBefore = retryNotBefore[task.id] ?: 0L
                    if (System.currentTimeMillis() < notBefore) continue
                    if (!canStartNow(task, settings)) continue
                    launchTask(task, settings)
                }
            }
        }

        private suspend fun canStartNow(
            task: DownloadEntity,
            settings: EngineSettings,
        ): Boolean {
            val online = networkMonitor.isOnline.value
            if (!online) {
                // Auto-resume ON parks the task in WAITING_NETWORK (engine wakes it the moment
                // connectivity returns). OFF respects the user's choice: PAUSED with the reason
                // persisted, so the UI can explain why and nothing restarts by itself.
                val target = if (settings.autoResume) DownloadStatus.WAITING_NETWORK else DownloadStatus.PAUSED
                if (task.status != target) {
                    scope.launch {
                        store.updateStatus(task.id, target, DownloadError.NETWORK_UNAVAILABLE.name, null)
                    }
                }
                return false
            }
            val wantsWifi = TaskWifiPolicyResolver.requiresWifi(task.wifiPolicy, task.wifiOnly, settings.wifiOnly)
            if (wantsWifi && !networkMonitor.isOnWifi.value) {
                // Persist WHY the task is held so the UI can say "Waiting for Wi-Fi" instead of
                // the generic "Waiting for network" while cellular data is working fine.
                if (task.status != DownloadStatus.WAITING_NETWORK || task.errorCode != DownloadError.WIFI_REQUIRED.name) {
                    scope.launch {
                        store.updateStatus(task.id, DownloadStatus.WAITING_NETWORK, DownloadError.WIFI_REQUIRED.name, null)
                    }
                }
                return false
            }
            val needed = if (task.totalBytes > 0) task.totalBytes - task.downloadedBytes else 128L * 1024L * 1024L
            if (!storage.hasFreeSpace(needed.coerceAtLeast(0))) {
                if (task.status != DownloadStatus.WAITING_STORAGE) {
                    scope.launch { store.updateStatus(task.id, DownloadStatus.WAITING_STORAGE) }
                }
                return false
            }
            if (settings.scheduleEnabled &&
                !ScheduleWindow.activeNow(
                    enabled = settings.scheduleEnabled,
                    startMinuteOfDay = settings.scheduleStartMin,
                    endMinuteOfDay = settings.scheduleEndMin,
                    nowMinuteOfDay = ScheduleWindow.nowMinuteOfDay(),
                )
            ) {
                // Night quota: persist WHY the task is held ("Waiting for schedule") without
                // flip-flopping the database — only write when the hold is not already recorded.
                if (task.status != DownloadStatus.WAITING_SCHEDULED || task.errorCode != null) {
                    scope.launch { store.updateStatus(task.id, DownloadStatus.WAITING_SCHEDULED, null, null) }
                }
                return false
            }
            return true
        }

        private fun launchTask(
            task: DownloadEntity,
            settings: EngineSettings,
        ) {
            val id = task.id
            val control =
                TaskControl(
                    wifiPolicy = task.wifiPolicy,
                    legacyWifiOnly = task.wifiOnly,
                    wifiOnlyRequired = TaskWifiPolicyResolver.requiresWifi(task.wifiPolicy, task.wifiOnly, settings.wifiOnly),
                )
            controls[id] = control
            running[id] =
                scope.launch {
                    try {
                        taskRunner.run(
                            id = id,
                            settings = settings,
                            control = control,
                            segmentCapFor = ::segmentCapFor,
                            onEnded = { endedId ->
                                scope.launch {
                                    noteHostThrottleFromStore(endedId)
                                    pump()
                                }
                            },
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        store.updateStatus(id, DownloadStatus.FAILED, DownloadError.UNKNOWN.name, e.message)
                    } finally {
                        controls.remove(id)
                        running.remove(id)
                        scope.launch { pump() }
                    }
                }
        }

        private suspend fun noteHostThrottleFromStore(id: String) {
            val entity = store.getById(id) ?: return
            val code = entity.errorCode ?: return
            when (code) {
                DownloadError.RATE_LIMITED.name -> {
                    val host = CookieScopePolicy.hostOf(entity.finalUrl ?: entity.url)
                    noteThrottled(host, DEFAULT_THROTTLE_MS)
                    retryNotBefore[id] = System.currentTimeMillis() + DEFAULT_THROTTLE_MS
                }
                // TaskRunner auto-requeued this task after a recoverable failure: hold it for a
                // fixed cool-down before the next attempt instead of hammering the server.
                else ->
                    if (entity.status == DownloadStatus.QUEUED) {
                        retryNotBefore[id] = System.currentTimeMillis() + RETRY_DELAY_MS
                    }
            }
        }

        private suspend fun recoverInterruptedTasks() {
            store.interrupted().forEach { entity ->
                // MERGING/VERIFYING tasks may be mid-finalization; restart them as queued.
                store.updateStatus(entity.id, DownloadStatus.QUEUED, null, null)
            }
            // Reconcile temp files: remove orphaned dirs, truncate oversized parts on next run.
            val all = store.getAllNow()
            storage.cleanupOrphans(all.map { it.id }.toSet())
        }

        /**
         * Re-queues held tasks whose blocking reason is gone. Tasks whose reason persists
         * (offline, or Wi-Fi required but absent) keep their status — otherwise they would
         * flip-flop between QUEUED and WAITING_* on every tick and churn the database.
         */
        private suspend fun wakeWaitingTasks() {
            val now = System.currentTimeMillis()
            val online = networkMonitor.isOnline.value
            val onWifi = networkMonitor.isOnWifi.value
            val settings = settingsRepository.snapshot()
            store.getAllNow().forEach { entity ->
                if (entity.archivedAt != null) return@forEach
                val waiting =
                    entity.status == DownloadStatus.WAITING_NETWORK ||
                        entity.status == DownloadStatus.WAITING_STORAGE ||
                        entity.status == DownloadStatus.WAITING_SCHEDULED
                if (!waiting) return@forEach
                val notBefore = retryNotBefore[entity.id] ?: 0L
                if (now < notBefore) return@forEach
                if (entity.status == DownloadStatus.WAITING_NETWORK) {
                    if (!online) return@forEach
                    if (TaskWifiPolicyResolver.requiresWifi(entity.wifiPolicy, entity.wifiOnly, settings.wifiOnly) && !onWifi) return@forEach
                    if (!settings.autoResume && entity.errorCode != DownloadError.WIFI_REQUIRED.name) {
                        // Auto-resume was switched off after the task parked: keep it paused
                        // (with the reason persisted) instead of restarting on reconnect.
                        store.updateStatus(entity.id, DownloadStatus.PAUSED, DownloadError.NETWORK_UNAVAILABLE.name, null)
                        return@forEach
                    }
                }
                if (entity.status == DownloadStatus.WAITING_SCHEDULED) {
                    // The 15 s ticker re-checks the settings snapshot: wake only once the
                    // schedule window is active again (or the feature was switched off).
                    val windowActive =
                        ScheduleWindow.activeNow(
                            enabled = settings.scheduleEnabled,
                            startMinuteOfDay = settings.scheduleStartMin,
                            endMinuteOfDay = settings.scheduleEndMin,
                            nowMinuteOfDay = ScheduleWindow.nowMinuteOfDay(),
                        )
                    if (!windowActive) return@forEach
                }
                store.updateStatus(entity.id, DownloadStatus.QUEUED, null, null)
            }
        }

        companion object {
            private const val TICKER_INTERVAL_MS = 15_000L
            private const val DEFAULT_THROTTLE_MS = 30_000L

            /** Cool-down between automatic retries of a failed attempt. */
            private const val RETRY_DELAY_MS = 30_000L
            private const val MIN_THROTTLED_SEGMENTS = 2
        }
    }
