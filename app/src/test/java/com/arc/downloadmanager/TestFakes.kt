package com.arc.downloadmanager

import com.arc.downloadmanager.data.db.DownloadEntity
import com.arc.downloadmanager.data.db.SegmentEntity
import com.arc.downloadmanager.data.settings.EngineSettings
import com.arc.downloadmanager.domain.model.DownloadStatus
import com.arc.downloadmanager.domain.model.Priority
import com.arc.downloadmanager.domain.model.TaskWifiPolicy
import com.arc.downloadmanager.engine.ConnectivityView
import com.arc.downloadmanager.engine.CookieProvider
import com.arc.downloadmanager.engine.EngineSettingsSource
import com.arc.downloadmanager.engine.FilenameDetector
import com.arc.downloadmanager.engine.TaskStorage
import com.arc.downloadmanager.engine.store.DownloadStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.io.File

/** Thread-safe in-memory [DownloadStore] for JVM tests. */
class InMemoryDownloadStore : DownloadStore {
    private val mutex = Any()
    private val downloads = linkedMapOf<String, DownloadEntity>()
    private val segments = linkedMapOf<String, LinkedHashMap<Int, SegmentEntity>>()

    override fun observeAll(): Flow<List<DownloadEntity>> = MutableStateFlow(0).map { synchronized(mutex) { downloads.values.toList() } }

    override fun observeVisible(): Flow<List<DownloadEntity>> =
        MutableStateFlow(0).map { synchronized(mutex) { downloads.values.filter { it.archivedAt == null } } }

    override fun observeArchived(): Flow<List<DownloadEntity>> =
        MutableStateFlow(0).map { synchronized(mutex) { downloads.values.filter { it.archivedAt != null } } }

    override fun observeById(id: String): Flow<DownloadEntity?> = MutableStateFlow(0).map { synchronized(mutex) { downloads[id] } }

    override suspend fun getById(id: String): DownloadEntity? = synchronized(mutex) { downloads[id] }

    override suspend fun getAllNow(): List<DownloadEntity> = synchronized(mutex) { downloads.values.toList() }

    override suspend fun getByUrl(url: String): List<DownloadEntity> = synchronized(mutex) { downloads.values.filter { it.url == url } }

    override suspend fun pending(): List<DownloadEntity> =
        synchronized(mutex) { downloads.values.filter { it.status.isRunningCandidate && it.archivedAt == null } }

    override suspend fun running(): List<DownloadEntity> = synchronized(mutex) { downloads.values.filter { it.status.isActive && it.archivedAt == null } }

    override suspend fun interrupted(): List<DownloadEntity> = synchronized(mutex) { downloads.values.filter { it.status.isActive && it.archivedAt == null } }

    override fun observeActiveCount(): Flow<Int> = MutableStateFlow(0).map { synchronized(mutex) { downloads.values.count { it.status.isActive } } }

    override suspend fun insert(entity: DownloadEntity): Unit = synchronized(mutex) { downloads[entity.id] = entity }

    override suspend fun update(entity: DownloadEntity): Unit = synchronized(mutex) { downloads[entity.id] = entity }

    override suspend fun updateProgress(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long,
    ): Unit =
        synchronized(mutex) {
            downloads[id]?.let { downloads[id] = it.copy(downloadedBytes = downloadedBytes, totalBytes = totalBytes) }
        }

    override suspend fun updateStatus(
        id: String,
        status: DownloadStatus,
        errorCode: String?,
        errorMessage: String?,
    ): Unit =
        synchronized(mutex) {
            downloads[id]?.let {
                downloads[id] =
                    it.copy(
                        status = status,
                        errorCode = errorCode,
                        errorMessage = errorMessage,
                        updatedAt = System.currentTimeMillis(),
                    )
            }
        }

    override suspend fun resetForRetry(id: String): Unit =
        synchronized(mutex) {
            downloads[id]?.let {
                downloads[id] =
                    it.copy(
                        status = DownloadStatus.QUEUED,
                        errorCode = null,
                        errorMessage = null,
                        retryCount = 0,
                    )
            }
        }

    override suspend fun incrementRetry(id: String): Unit =
        synchronized(mutex) {
            downloads[id]?.let { downloads[id] = it.copy(retryCount = it.retryCount + 1) }
        }

    override suspend fun updateFinalUri(
        id: String,
        uri: String?,
    ): Unit =
        synchronized(mutex) {
            downloads[id]?.let { downloads[id] = it.copy(finalUri = uri) }
        }

    override suspend fun delete(id: String): Unit =
        synchronized(mutex) {
            downloads.remove(id)
            segments.remove(id)
        }

    override suspend fun deleteMany(ids: List<String>): Unit =
        synchronized(mutex) {
            ids.forEach { id ->
                downloads.remove(id)
                segments.remove(id)
            }
        }

    override suspend fun clearFinished(): Int =
        synchronized(mutex) {
            val doomed =
                downloads.values.filter {
                    (it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.CANCELED) && it.archivedAt == null
                }
            doomed.forEach { downloads.remove(it.id) }
            doomed.size
        }

    override suspend fun setArchived(
        ids: List<String>,
        archivedAt: Long?,
    ): Unit =
        synchronized(mutex) {
            ids.forEach { id ->
                downloads[id]?.let { downloads[id] = it.copy(archivedAt = archivedAt) }
            }
        }

    override suspend fun updateMeta(
        id: String,
        url: String,
        filename: String,
    ): Unit =
        synchronized(mutex) {
            downloads[id]?.let { downloads[id] = it.copy(url = url, filename = filename) }
        }

    override suspend fun updateOptions(
        id: String,
        url: String,
        filename: String,
        wifiPolicy: TaskWifiPolicy?,
        filenamePinned: Boolean,
        segmentsPlanned: Int,
        priority: Priority,
    ): Unit =
        synchronized(mutex) {
            downloads[id]?.let {
                downloads[id] =
                    it.copy(
                        url = url,
                        filename = filename,
                        wifiPolicy = wifiPolicy,
                        filenamePinned = filenamePinned,
                        segmentsPlanned = segmentsPlanned,
                        segmentsAuto = segmentsPlanned <= 0,
                        priority = priority,
                    )
            }
        }

    override suspend fun totalDownloadedBytes(): Long = synchronized(mutex) { downloads.values.sumOf { it.downloadedBytes } }

    override suspend fun segmentsFor(downloadId: String): List<SegmentEntity> =
        synchronized(mutex) { segments[downloadId]?.values?.sortedBy { it.index } ?: emptyList() }

    override fun observeSegments(downloadId: String): Flow<List<SegmentEntity>> =
        MutableStateFlow(0).map { synchronized(mutex) { segments[downloadId]?.values?.sortedBy { it.index } ?: emptyList() } }

    override suspend fun saveSegments(list: List<SegmentEntity>) =
        synchronized(mutex) {
            val map = segments.getOrPut(list.firstOrNull()?.downloadId ?: return) { LinkedHashMap() }
            list.forEach { map[it.index] = it }
        }

    override suspend fun updateSegmentProgress(
        downloadId: String,
        index: Int,
        downloadedBytes: Long,
        status: DownloadStatus,
    ): Unit =
        synchronized(mutex) {
            segments[downloadId]?.get(index)?.let {
                segments[downloadId]!![index] = it.copy(downloadedBytes = downloadedBytes, status = status)
            }
        }

    override suspend fun totalSegmentBytes(downloadId: String): Long = synchronized(mutex) { segments[downloadId]?.values?.sumOf { it.downloadedBytes } ?: 0L }

    override suspend fun deleteSegments(downloadId: String): Unit = synchronized(mutex) { segments.remove(downloadId) }
}

/** Temp-dir based [TaskStorage] for JVM tests. */
class FakeTaskStorage(
    private val root: File,
    /** Injectable destination-conflict report (default: nothing ever conflicts). */
    var conflict: (DownloadEntity) -> Boolean = { false },
) : TaskStorage {
    override fun partFile(
        downloadId: String,
        index: Int,
    ): File = File(File(root, downloadId).apply { mkdirs() }, "part_$index")

    override fun stagingFile(
        downloadId: String,
        filename: String,
    ): File = File(root, "${downloadId}_$filename")

    override fun torrentDir(downloadId: String): File = File(File(root, "torrents").apply { mkdirs() }, downloadId).apply { mkdirs() }

    override fun hlsDir(downloadId: String): File = File(File(root, downloadId).apply { mkdirs() }, "hls").apply { mkdirs() }

    override fun reconcilePart(
        downloadId: String,
        index: Int,
        recordedBytes: Long,
    ): Long {
        val file = partFile(downloadId, index)
        if (!file.exists()) return 0L
        if (file.length() > recordedBytes) {
            java.io.RandomAccessFile(file, "rw").use { it.setLength(recordedBytes) }
        }
        return file.length()
    }

    override fun cleanup(downloadId: String) {
        File(root, downloadId).deleteRecursively()
    }

    override fun cleanupOrphans(validIds: Set<String>): Int = 0

    override suspend fun hasFreeSpace(bytesNeeded: Long): Boolean = true

    override suspend fun finalize(
        entity: DownloadEntity,
        staged: File,
        overwrite: Boolean,
    ): String {
        val name =
            if (overwrite) {
                entity.filename
            } else {
                FilenameDetector.uniqueName(entity.filename) { candidate -> File(root, "final_$candidate").exists() }
            }
        val dest = File(root, "final_$name")
        staged.copyTo(dest, overwrite = true)
        staged.delete()
        return dest.toURI().toString()
    }

    override suspend fun destinationConflict(entity: DownloadEntity): Boolean = conflict(entity)

    override suspend fun renameExisting(entity: DownloadEntity): Boolean {
        val existing = File(root, "final_${entity.filename}")
        if (!existing.exists()) return true
        val newName =
            FilenameDetector.uniqueName(entity.filename) { candidate -> File(root, "final_$candidate").exists() }
        return existing.renameTo(File(root, "final_$newName"))
    }

    override fun findStagedFile(downloadId: String): File? = root.listFiles()?.firstOrNull { it.isFile && it.name.startsWith("${downloadId}_") }

    override suspend fun finalizeFolder(
        files: List<File>,
        folderName: String,
        destinationUri: String?,
    ): List<String> {
        val folder = File(root, "final_folder_$folderName").apply { mkdirs() }
        return files.map { file ->
            val target = File(folder, file.name)
            file.copyTo(target, overwrite = true)
            target.toURI().toString()
        }
    }

    override suspend fun deleteFinal(finalUri: String?): Boolean {
        if (finalUri == null) return false
        val path = runCatching { java.net.URI(finalUri).path }.getOrNull() ?: return false
        return File(path).delete()
    }
}

class FakeConnectivity(initialOnline: Boolean = true) : ConnectivityView {
    override val isOnline: MutableStateFlow<Boolean> = MutableStateFlow(initialOnline)
    override val isOnWifi: MutableStateFlow<Boolean> = MutableStateFlow(true)
    override val isMetered: MutableStateFlow<Boolean> = MutableStateFlow(false)

    override fun refreshNow() {
        // Static fake: the current values are already "live".
    }
}

class FixedSettingsSource(var current: EngineSettings = EngineSettings()) : EngineSettingsSource {
    override suspend fun snapshot(): EngineSettings = current

    override val settings: Flow<EngineSettings> = MutableStateFlow(EngineSettings()).map { current }
}

class FixedCookieProvider(private val cookies: Map<String, String> = emptyMap()) : CookieProvider {
    override fun cookiesFor(url: String): String? = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }.ifBlank { null }
}
