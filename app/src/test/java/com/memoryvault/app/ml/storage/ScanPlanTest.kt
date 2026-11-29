package com.memoryvault.app.ml.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanPlanTest {

    private fun file(id: String, modified: Long, mime: String = "image/png", size: Long = 1_000) =
        FolderEntry(documentId = id, name = "$id.png", mimeType = mime, sizeBytes = size, lastModified = modified)

    @Test
    fun `a folder never scanned yields every usable file, oldest first`() {
        val batch = ScanPlan.plan(listOf(file("c", 300), file("a", 100), file("b", 200)), lastScan = 0, now = 1_000)
        assertEquals(listOf("a", "b", "c"), batch.files.map { it.documentId })
        assertFalse(batch.moreWaiting)
        assertEquals("everything taken: next time look only at newer files", 1_000L, batch.nextCutoff)
    }

    @Test
    fun `files not changed since the last scan are not looked at`() {
        val batch = ScanPlan.plan(listOf(file("old", 100), file("new", 900)), lastScan = 500, now = 1_000)
        assertEquals(listOf("new"), batch.files.map { it.documentId })
    }

    @Test
    fun `a file with no date is always looked at`() {
        val batch = ScanPlan.plan(listOf(file("undated", 0)), lastScan = 500, now = 1_000)
        assertEquals(listOf("undated"), batch.files.map { it.documentId })
    }

    @Test
    fun `folders, videos and files that are too big are skipped`() {
        val entries = listOf(
            file("dir", 900, mime = ScanPlan.DIRECTORY),
            file("film", 900, mime = "video/mp4"),
            file("huge", 900, size = ScanPolicy.MAX_FILE_BYTES + 1),
            file("empty", 900, size = 0),
            file("ok", 900),
        )
        assertEquals(listOf("ok"), ScanPlan.plan(entries, lastScan = 0, now = 1_000).files.map { it.documentId })
    }

    @Test
    fun `files already saved are not taken again`() {
        val batch = ScanPlan.plan(listOf(file("a", 100), file("b", 200)), lastScan = 0, now = 1_000, alreadySaved = { it == "a" })
        assertEquals(listOf("b"), batch.files.map { it.documentId })
    }

    @Test
    fun `a big folder is taken in batches and the cutoff stops where the batch stopped`() {
        val entries = (1..120).map { file("f$it", it * 10L) }
        val first = ScanPlan.plan(entries, lastScan = 0, now = 99_999)
        assertEquals(ScanPlan.MAX_PER_RUN, first.files.size)
        assertTrue(first.moreWaiting)
        assertEquals("the oldest fifty", "f1", first.files.first().documentId)
        assertEquals(500L, first.nextCutoff)

        // The next run starts at the cutoff (inclusive), skipping what is already saved.
        val saved = first.files.map { it.documentId }.toSet()
        val second = ScanPlan.plan(entries, lastScan = first.nextCutoff, now = 99_999, alreadySaved = { it in saved })
        assertEquals("f51", second.files.first().documentId)
        assertEquals(ScanPlan.MAX_PER_RUN, second.files.size)
        assertTrue(second.moreWaiting)

        val savedTwo = saved + second.files.map { it.documentId }
        val third = ScanPlan.plan(entries, lastScan = second.nextCutoff, now = 99_999, alreadySaved = { it in savedTwo })
        assertEquals(20, third.files.size)
        assertFalse(third.moreWaiting)
        assertEquals(99_999L, third.nextCutoff)
    }

    @Test
    fun `files that share the time of the cut are not lost`() {
        // Sixty files with the same time: the first run takes fifty, the cutoff equals their time, the rest are found next run.
        val entries = (1..60).map { file("s$it", 700) }
        val first = ScanPlan.plan(entries, lastScan = 0, now = 5_000)
        assertEquals(50, first.files.size)
        assertEquals(700L, first.nextCutoff)
        val saved = first.files.map { it.documentId }.toSet()
        val second = ScanPlan.plan(entries, lastScan = first.nextCutoff, now = 5_000, alreadySaved = { it in saved })
        assertEquals(10, second.files.size)
    }

    @Test
    fun `a file to try again is taken however old it is, without moving the cutoff`() {
        val entries = listOf(file("failed", 100), file("new", 900))
        val batch = ScanPlan.plan(entries, lastScan = 500, now = 1_000, retry = setOf("failed"))
        assertEquals(listOf("new", "failed"), batch.files.map { it.documentId })
        assertEquals(1_000L, batch.nextCutoff)
        assertFalse(batch.moreWaiting)
    }

    @Test
    fun `files to try again do not ask for a further run or hold back newer files`() {
        val entries = (1..60).map { file("f$it", it * 10L) }
        val failed = (1..50).map { "f$it" }.toSet()
        val batch = ScanPlan.plan(entries, lastScan = 0, now = 9_999, retry = failed)
        assertEquals("f51", batch.files.first().documentId)
        assertEquals(60, batch.files.size)
        assertFalse(batch.moreWaiting)
    }

    @Test
    fun `an empty folder takes nothing`() {
        val batch = ScanPlan.plan(emptyList(), lastScan = 0, now = 42)
        assertTrue(batch.files.isEmpty())
        assertEquals(42L, batch.nextCutoff)
    }
}
