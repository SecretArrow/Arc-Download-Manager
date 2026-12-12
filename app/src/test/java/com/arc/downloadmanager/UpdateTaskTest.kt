package com.arc.downloadmanager

import com.arc.downloadmanager.data.db.DownloadEntity
import com.arc.downloadmanager.data.settings.EngineSettings
import com.arc.downloadmanager.domain.model.DownloadStatus
import com.arc.downloadmanager.domain.model.TaskWifiPolicy
import com.arc.downloadmanager.engine.DownloadEngine
import com.arc.downloadmanager.engine.DownloadError
import com.arc.downloadmanager.engine.SpeedLimitHolder
import com.arc.downloadmanager.engine.torrent.TorrentEngine
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

/**
 * Range-capable, throttled file server so tasks stay mid-DOWNLOAD long enough to exercise
 * Edit-task saves against a RUNNING task.
 */
private class ThrottledRangeDispatcher(
    private val body: ByteArray,
    private val disposition: String? = null,
) : Dispatcher() {
    val etag = "\"arc-edit-etag\""

    override fun dispatch(request: RecordedRequest): MockResponse {
        val rangeHeader = request.getHeader("Range")
        val response =
            if (rangeHeader != null) {
                val match = Regex("bytes=(\\d+)-(\\d+)?").find(rangeHeader) ?: return MockResponse().setResponseCode(416)
                val start = match.groupValues[1].toLong()
                val end = (match.groupValues[2].toLongOrNull() ?: (body.size - 1L)).coerceAtMost(body.size - 1L)
                if (start > end || start >= body.size) return MockResponse().setResponseCode(416)
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes $start-$end/${body.size}")
                    .setBody(Buffer().write(body.copyOfRange(start.toInt(), (end + 1).toInt())))
            } else {
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Length", body.size.toString())
                    .setBody(Buffer().write(body))
            }
        response.setHeader("Accept-Ranges", "bytes")
        response.setHeader("ETag", etag)
        disposition?.let { response.setHeader("Content-Disposition", it) }
        // ~16 KB/s: slow enough to edit mid-transfer, fast enough to finish soon after.
        return response.throttleBody(16 * 1024, 1, TimeUnit.SECONDS)
    }
}

/** Engine-level tests for Edit-task saves (DownloadEngine.updateTask). */
class UpdateTaskTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryDownloadStore
    private lateinit var connectivity: FakeConnectivity
    private lateinit var engine: DownloadEngine
    private val payload = ByteArray(256 * 1024) { (it % 251).toByte() }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = InMemoryDownloadStore()
        connectivity = FakeConnectivity(initialOnline = true)
        connectivity.isOnWifi.value = false // "cellular": online but not Wi-Fi
        engine =
            DownloadEngine(
                store = store,
                baseClient = OkHttpClient(),
                storage = FakeTaskStorage(tmp.newFolder("storage")),
                settingsRepository = FixedSettingsSource(EngineSettings(maxConcurrentFiles = 2)),
                networkMonitor = connectivity,
                cookieProvider = FixedCookieProvider(),
                speedLimitHolder = SpeedLimitHolder(),
                torrentEngine = TorrentEngine(),
            )
        engine.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun awaitStatus(
        id: String,
        vararg statuses: DownloadStatus,
        timeoutMs: Long = 20_000,
    ): DownloadEntity =
        runBlocking {
            withTimeout(timeoutMs) {
                while (true) {
                    store.getById(id)?.let { if (it.status in statuses) return@withTimeout it }
                    // delay (not Thread.sleep) keeps this loop cancellable: withTimeout
                    // can never fire inside a loop without suspension points.
                    kotlinx.coroutines.delay(50)
                }
                @Suppress("UNREACHABLE_CODE")
                throw IllegalStateException()
            }
        }

    /** Waits until the task has flushed at least one byte of progress. */
    private fun awaitProgress(
        id: String,
        timeoutMs: Long = 20_000,
    ) {
        runBlocking {
            withTimeout(timeoutMs) {
                while (store.getById(id)?.downloadedBytes ?: 0L <= 0L) {
                    kotlinx.coroutines.delay(50)
                }
            }
        }
    }

    private fun enqueue(path: String): DownloadEntity {
        val task =
            DownloadEntity(
                id = "task-${System.nanoTime()}",
                url = server.url(path).toString(),
                filename = "file.bin",
            )
        runBlocking { engine.enqueue(task) }
        return task
    }

    @Test
    fun `switching a running task to Wi-Fi-only parks it in WAITING_NETWORK`() {
        server.dispatcher = ThrottledRangeDispatcher(payload)
        val task = enqueue("/wifi")
        // Multi-segment HTTP transfers keep the task in CONNECTING while segments stream.
        awaitStatus(task.id, DownloadStatus.CONNECTING, DownloadStatus.DOWNLOADING)
        awaitProgress(task.id)

        val applied =
            runBlocking {
                engine.updateTask(task.id, filename = "file.bin", wifiPolicy = TaskWifiPolicy.WIFI_ONLY)
            }
        assertTrue(applied)

        val parked = awaitStatus(task.id, DownloadStatus.WAITING_NETWORK, DownloadStatus.PAUSED)
        assertEquals(DownloadStatus.WAITING_NETWORK, parked.status)
        assertEquals(DownloadError.WIFI_REQUIRED.name, parked.errorCode)
        assertEquals(TaskWifiPolicy.WIFI_ONLY, parked.wifiPolicy)
    }

    @Test
    fun `relaxing a Wi-Fi-held task to any network wakes it`() {
        server.dispatcher = ThrottledRangeDispatcher(payload)
        val task = enqueue("/relax")
        awaitStatus(task.id, DownloadStatus.CONNECTING, DownloadStatus.DOWNLOADING)
        awaitProgress(task.id)
        runBlocking { engine.updateTask(task.id, filename = "file.bin", wifiPolicy = TaskWifiPolicy.WIFI_ONLY) }
        awaitStatus(task.id, DownloadStatus.WAITING_NETWORK)

        val applied =
            runBlocking {
                engine.updateTask(task.id, filename = "file.bin", wifiPolicy = TaskWifiPolicy.ANY_NETWORK)
            }
        assertTrue(applied)

        val done = awaitStatus(task.id, DownloadStatus.COMPLETED)
        assertEquals(TaskWifiPolicy.ANY_NETWORK, done.wifiPolicy)
        assertEquals(payload.size.toLong(), done.downloadedBytes)
    }

    @Test
    fun `URL change on a paused task discards partial progress`() {
        server.dispatcher = ThrottledRangeDispatcher(payload)
        val task = enqueue("/original")
        awaitStatus(task.id, DownloadStatus.CONNECTING, DownloadStatus.DOWNLOADING)
        awaitProgress(task.id)
        engine.pause(task.id)
        val paused = awaitStatus(task.id, DownloadStatus.PAUSED)
        assertTrue("expected partial progress before the edit", paused.downloadedBytes > 0)

        val applied =
            runBlocking {
                engine.updateTask(task.id, url = server.url("/moved").toString(), filename = "file.bin")
            }
        assertTrue(applied)
        val reset = runBlocking { store.getById(task.id) }!!
        assertEquals(0L, reset.downloadedBytes)
        assertEquals(server.url("/moved").toString(), reset.url)
        assertEquals(false, reset.resumable)

        engine.resume(task.id)
        val done = awaitStatus(task.id, DownloadStatus.COMPLETED)
        assertEquals(payload.size.toLong(), done.downloadedBytes)
    }

    @Test
    fun `a manually renamed task ignores the server's Content-Disposition name`() {
        server.dispatcher = ThrottledRangeDispatcher(payload, disposition = "attachment; filename=\"server-name.zip\"")
        val task = enqueue("/rename")
        awaitStatus(task.id, DownloadStatus.CONNECTING, DownloadStatus.DOWNLOADING)
        awaitProgress(task.id)
        engine.pause(task.id)
        awaitStatus(task.id, DownloadStatus.PAUSED)

        val applied = runBlocking { engine.updateTask(task.id, filename = "renamed.zip") }
        assertTrue(applied)
        val edited = runBlocking { store.getById(task.id) }!!
        assertEquals("renamed.zip", edited.filename)
        assertTrue(edited.filenamePinned)

        engine.resume(task.id)
        val done = awaitStatus(task.id, DownloadStatus.COMPLETED)
        assertEquals("renamed.zip", done.filename)
        assertNotNull(done.finalUri)
        assertTrue("final artifact keeps the user's name", done.finalUri!!.endsWith("renamed.zip"))
    }
}
