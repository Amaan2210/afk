package io.github.amaankhan63.afk.ui.session

import io.github.amaankhan63.afk.data.protocol.AfkError
import io.github.amaankhan63.afk.data.sessions.FakeSessionsRepository
import io.github.amaankhan63.afk.data.uploads.PickedFile
import io.github.amaankhan63.afk.data.uploads.PickedFiles
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class) // UnconfinedTestDispatcher
class AttachmentsTest {
    private val repo = FakeSessionsRepository()
    private val uploaded = mutableListOf<String>()
    private val removed = mutableListOf<String>()

    /** Files by URI: their names and bytes. */
    private class Files(val byUri: Map<String, Pair<String, ByteArray>>) : PickedFiles {
        override fun describe(uri: String): PickedFile? =
            byUri[uri]?.let { (name, bytes) -> PickedFile(name, bytes.size.toLong()) }

        override fun open(uri: String): InputStream? =
            byUri[uri]?.let { ByteArrayInputStream(it.second) }
    }

    /** A file that says it is larger than it is: only its size is read. */
    private class Huge : PickedFiles {
        override fun describe(uri: String) = PickedFile("huge.mov", UPLOAD_MAX_BYTES + 1)

        override fun open(uri: String): InputStream? = null
    }

    private fun TestScope.attachments(files: PickedFiles) = Attachments(
        repo,
        files,
        "s_1",
        backgroundScope,
        onUploaded = { uploaded += it },
        onRemoved = { removed += it },
        io = UnconfinedTestDispatcher(testScheduler)
    )

    private val bigFile = ByteArray(UPLOAD_CHUNK_BYTES * 2 + 100) { (it % 251).toByte() }

    @Test fun aFileGoesInHalfMegabyteChunksThenItsPathIsAdded() = runTest(
        UnconfinedTestDispatcher()
    ) {
        val a = attachments(Files(mapOf("content://1" to ("big.bin" to bigFile))))
        a.add(listOf("content://1"))

        assertEquals(listOf(Triple("s_1", "big.bin", bigFile.size.toLong())), repo.uploadsBegun)
        assertEquals(
            listOf(0L, UPLOAD_CHUNK_BYTES.toLong(), 2L * UPLOAD_CHUNK_BYTES),
            repo.chunksSent.map { it.second }
        )
        val joined = repo.chunksSent.map { it.third }.reduce { x, y -> x + y }
        assertArrayEquals(bigFile, joined)
        val chip = a.items.value.single()
        assertEquals(Attachment.State.Done, chip.state)
        assertEquals("C:\\up\\big.bin", chip.path)
        assertEquals(listOf("C:\\up\\big.bin"), uploaded)
    }

    @Test fun tooLargeOrUnreadableFailsWithNoRetry() = runTest(UnconfinedTestDispatcher()) {
        val huge = attachments(Huge())
        huge.add(listOf("content://huge"))
        val gone = attachments(Files(emptyMap()))
        gone.add(listOf("content://gone"))

        assertTrue(repo.uploadsBegun.isEmpty())
        val tooLarge = huge.items.value.single()
        assertEquals(Attachment.State.Failed, tooLarge.state)
        assertEquals("Over 50 MB", chipStatus(tooLarge))
        val unreadable = gone.items.value.single()
        assertFalse(unreadable.canRetry)
        assertEquals("Can't read this file", chipStatus(unreadable))
    }

    @Test fun aFailedChunkDropsTheUploadThenRetry() = runTest(UnconfinedTestDispatcher()) {
        repo.chunkResult = { _, _, _ -> Result.failure(AfkError("timeout", "too slow")) }
        val a = attachments(Files(mapOf("content://1" to ("a.txt" to "hello".toByteArray()))))
        a.add(listOf("content://1"))

        val failed = a.items.value.single()
        assertEquals(Attachment.State.Failed, failed.state)
        assertTrue(failed.canRetry)
        assertEquals("too slow · Retry", chipStatus(failed))
        assertEquals(listOf("u_a.txt"), repo.uploadsCancelled)

        repo.chunkResult = { _, offset, bytes -> Result.success(offset + bytes.size) }
        a.retry(failed.key)
        assertEquals(Attachment.State.Done, a.items.value.single().state)
        assertEquals(listOf("C:\\up\\a.txt"), uploaded)
    }

    @Test fun removingAnUploadingChipStopsIt() = runTest(UnconfinedTestDispatcher()) {
        repo.chunkGate = CompletableDeferred()
        val a = attachments(Files(mapOf("content://1" to ("a.txt" to "hello".toByteArray()))))
        a.add(listOf("content://1"))
        val chip = a.items.value.single()
        assertEquals(Attachment.State.Uploading, chip.state)

        a.remove(chip.key)

        assertTrue(a.items.value.isEmpty())
        assertEquals(listOf("u_a.txt"), repo.uploadsCancelled)
        assertTrue(uploaded.isEmpty())
    }

    @Test fun removingADoneChipTakesItsPathOut() = runTest(UnconfinedTestDispatcher()) {
        val a = attachments(Files(mapOf("content://1" to ("a.txt" to "hi".toByteArray()))))
        a.add(listOf("content://1"))
        a.remove(a.items.value.single().key)

        assertEquals(listOf("C:\\up\\a.txt"), removed)
        assertTrue(repo.uploadsCancelled.isEmpty())
    }

    @Test fun sendingDropsOnlyTheDoneChips() = runTest(UnconfinedTestDispatcher()) {
        val files = Files(
            mapOf(
                "content://1" to ("done.txt" to "hi".toByteArray()),
                "content://2" to ("slow.txt" to "hello".toByteArray())
            )
        )
        val a = attachments(files)
        a.add(listOf("content://1"))
        repo.chunkGate = CompletableDeferred()
        a.add(listOf("content://2"))

        a.sent()

        assertEquals(listOf("slow.txt"), a.items.value.map { it.name })
    }

    @Test fun aPathGoesAtTheEndAndComesOutAgain() {
        assertEquals("C:\\a.png ", withPath("", "C:\\a.png"))
        assertEquals("look C:\\a.png ", withPath("look", "C:\\a.png"))
        assertEquals("look C:\\a.png ", withPath("look ", "C:\\a.png"))
        assertEquals("\"C:\\my files\\a.png\" ", withPath("", "C:\\my files\\a.png"))

        assertEquals("look and see", withoutPath("look C:\\a.png and see", "C:\\a.png"))
        assertEquals("look ", withoutPath("look \"C:\\my files\\a.png\" ", "C:\\my files\\a.png"))
        assertEquals("edited", withoutPath("edited", "C:\\a.png"))
    }
}
