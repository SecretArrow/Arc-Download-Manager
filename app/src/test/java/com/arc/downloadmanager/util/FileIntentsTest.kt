package com.arc.downloadmanager.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** The shared open/share MIME chain: extension first, stored second, generic last. */
class FileIntentsTest {
    @Test
    fun `extension wins over stored mime`() {
        // GitHub serves .apk as application/octet-stream — the installer needs the real type.
        assertEquals(
            "application/vnd.android.package-archive",
            FileIntents.viewMime("Arc-3.0.0.apk", "application/octet-stream"),
        )
    }

    @Test
    fun `extension lookup is case-insensitive`() {
        assertEquals("image/jpeg", FileIntents.viewMime("Photo.JPG", null))
    }

    @Test
    fun `unknown extension falls back to stored mime`() {
        assertEquals("application/x-weird", FileIntents.viewMime("data.zzz", "application/x-weird"))
    }

    @Test
    fun `no extension and no stored mime is generic`() {
        assertEquals("*/*", FileIntents.viewMime("README", null))
    }

    @Test
    fun `blank stored mime is ignored`() {
        assertEquals("*/*", FileIntents.viewMime("file.unknownext", "  "))
    }

    @Test
    fun `single file share uses its concrete type`() {
        assertEquals("video/mp4", FileIntents.viewMime("clip.mp4", null))
    }

    @Test
    fun `homogeneous collection keeps the shared type`() {
        assertEquals("video/x-matroska", FileIntents.collectionMime(listOf("a.mkv", "b.mkv"), null))
        assertEquals("video/mp4", FileIntents.collectionMime(listOf("a.mp4", "b.m4v"), null))
    }

    @Test
    fun `mixed video containers have no single concrete type`() {
        // mkv maps to matroska, mp4 to video/mp4 — they differ, so fall through.
        assertEquals("*/*", FileIntents.collectionMime(listOf("a.mkv", "b.mp4"), null))
        assertEquals("*/*", FileIntents.collectionMime(listOf("a.mkv", "b.mkv", "c.mp4"), null))
    }

    @Test
    fun `heterogeneous collection falls back to stored then generic`() {
        assertEquals("application/octet-stream", FileIntents.collectionMime(listOf("a.mp4", "b.mp3"), "application/octet-stream"))
        assertEquals("*/*", FileIntents.collectionMime(listOf("a.mp4", "b.mp3"), null))
    }

    @Test
    fun `empty collection uses stored mime`() {
        assertEquals("text/plain", FileIntents.collectionMime(emptyList(), "text/plain"))
        assertEquals("*/*", FileIntents.collectionMime(emptyList(), null))
    }

    @Test
    fun `torrent folder name with unknown extension never overrides real files`() {
        // The multi-file share used to derive its MIME from the folder name (no extension
        // -> null -> generic). Collection logic must look at the actual file names.
        assertEquals("video/mp4", FileIntents.collectionMime(listOf("S01E01.mp4", "S01E02.mp4"), null))
    }
}
