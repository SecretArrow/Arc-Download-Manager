package com.arc.downloadmanager.data.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Files tab MediaStore filter: only Arc's own folder may match — the old
 * startsWith("Download/Arc") prefix also swallowed sibling folders like Download/Archive.
 */
class FileFilterTest {
    @Test
    fun `arc folder root matches`() {
        assertTrue(FileRepository.isArcRelativePath("Download/Arc"))
    }

    @Test
    fun `arc subfolders match`() {
        assertTrue(FileRepository.isArcRelativePath("Download/Arc/"))
        assertTrue(FileRepository.isArcRelativePath("Download/Arc/Some Torrent/file.bin"))
    }

    @Test
    fun `sibling folders with a shared prefix do not match`() {
        assertFalse(FileRepository.isArcRelativePath("Download/Archive"))
        assertFalse(FileRepository.isArcRelativePath("Download/ArcX/file.bin"))
        assertFalse(FileRepository.isArcRelativePath("Download/Architecture"))
    }

    @Test
    fun `other locations do not match`() {
        assertFalse(FileRepository.isArcRelativePath("Download"))
        assertFalse(FileRepository.isArcRelativePath("Pictures/Arc"))
        assertFalse(FileRepository.isArcRelativePath(""))
    }
}
