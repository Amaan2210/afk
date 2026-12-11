package io.github.amaankhan63.afk.ui.session

import io.github.amaankhan63.afk.data.sessions.SessionsRepository
import io.github.amaankhan63.afk.data.uploads.PickedFiles
import java.io.InputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The largest file the laptop takes. */
const val UPLOAD_MAX_BYTES = 50L * 1024 * 1024

/** File bytes per chunk: half a megabyte keeps each message under the laptop's 1 MB limit. */
internal const val UPLOAD_CHUNK_BYTES = 512 * 1024

/** A file picked to send with the next message, as its chip shows it. */
data class Attachment(
    val key: String,
    val name: String,
    val size: Long,
    val sent: Long = 0,
    val state: State = State.Uploading,
    /** Where the file is on the laptop, once [State.Done]. */
    val path: String? = null,
    /** Why it failed, once [State.Failed]. */
    val error: String? = null,
    /** Whether trying again can help: not for a file too large or that cannot be read. */
    val canRetry: Boolean = false
) {
    enum class State { Uploading, Done, Failed }

    /** This chip once its upload failed for [why], which trying again may help. */
    fun failed(why: String) = copy(state = State.Failed, error = why, canRetry = true)

    /** How much is sent, 0 to 1. */
    val progress: Float get() = if (size > 0) (sent.toFloat() / size).coerceIn(0f, 1f) else 1f
}

/**
 * Files picked on the phone and sent to session [sessionId]'s uploads folder, half a megabyte at a
 * time. Once a file is on the laptop, [onUploaded] puts its path into the message; removing its
 * chip then takes the path out through [onRemoved]. Removing a chip while it uploads stops the
 * upload, and a failed one can be tried again.
 */
class Attachments(
    private val repo: SessionsRepository,
    private val files: PickedFiles,
    private val sessionId: String,
    private val scope: CoroutineScope,
    private val onUploaded: (path: String) -> Unit,
    private val onRemoved: (path: String) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO
) {
    private val list = MutableStateFlow<List<Attachment>>(emptyList())

    /** The chips, in the order the files were picked. */
    val items: StateFlow<List<Attachment>> = list

    private val uris = mutableMapOf<String, String>()
    private val jobs = mutableMapOf<String, Job>()
    private val uploadIds = mutableMapOf<String, String>()
    private var nextKey = 0

    /** Starts sending each of [picked], content URIs as strings. */
    fun add(picked: List<String>) {
        for (uri in picked) {
            val key = "a${nextKey++}"
            uris[key] = uri
            val file = files.describe(uri)
            val item = when {
                file == null -> failed(key, "file", 0, "Can't read this file")
                file.size > UPLOAD_MAX_BYTES -> failed(key, file.name, file.size, "Over 50 MB")
                else -> Attachment(key, file.name, file.size)
            }
            list.update { it + item }
            if (item.state == Attachment.State.Uploading) start(key)
        }
    }

    /** Takes chip [key] away: stops its upload, or takes its path out of the message. */
    fun remove(key: String) {
        val item = list.value.find { it.key == key } ?: return
        jobs.remove(key)?.cancel()
        val uploadId = uploadIds.remove(key)
        if (uploadId != null && item.state != Attachment.State.Done) repo.cancelUpload(uploadId)
        uris.remove(key)
        list.update { items -> items.filterNot { it.key == key } }
        if (item.state == Attachment.State.Done) item.path?.let(onRemoved)
    }

    /** Sends failed chip [key] again from the start. */
    fun retry(key: String) {
        val item = list.value.find { it.key == key } ?: return
        if (!item.canRetry || uris[key] == null) return
        val file = files.describe(uris.getValue(key))
        if (file == null || file.size > UPLOAD_MAX_BYTES) return
        set(key) { Attachment(key, file.name, file.size) }
        start(key)
    }

    /** The message went: the chips of files already in it are done with. */
    fun sent() {
        val done = list.value.filter { it.state == Attachment.State.Done }.map { it.key }.toSet()
        done.forEach { uris.remove(it) }
        list.update { items -> items.filterNot { it.key in done } }
    }

    private fun start(key: String) {
        jobs[key] = scope.launch {
            val error = upload(key)
            jobs.remove(key)
            if (error != null) set(key) { it.failed(error) }
        }
    }

    /** Sends chip [key]'s file; null once it is on the laptop, else why it is not. */
    private suspend fun upload(key: String): String? {
        val item = list.value.find { it.key == key } ?: return null
        val uri = uris[key] ?: return null
        val ready = repo.beginUpload(sessionId, item.name, item.size)
            .getOrElse { return it.message ?: "Upload failed" }
        uploadIds[key] = ready.uploadId
        if (item.size > 0) {
            val stream = withContext(io) { files.open(uri) } ?: return failUpload(key, CANT_READ)
            val error = stream.use { send(key, ready.uploadId, item.size, it) }
            if (error != null) return failUpload(key, error)
        }
        uploadIds.remove(key)
        // The path is in the message before the chip says done, so the two never disagree.
        onUploaded(ready.path)
        set(key) { it.copy(sent = it.size, state = Attachment.State.Done, path = ready.path) }
        return null
    }

    /** Sends [size] bytes of [stream] as upload [uploadId]; null once all went, else why not. */
    private suspend fun send(
        key: String,
        uploadId: String,
        size: Long,
        stream: InputStream
    ): String? {
        val buffer = ByteArray(UPLOAD_CHUNK_BYTES)
        var offset = 0L
        while (offset < size) {
            val want = minOf(UPLOAD_CHUNK_BYTES.toLong(), size - offset).toInt()
            val read = withContext(io) { readFully(stream, buffer, want) }
            if (read < want) return "The file got shorter while it was sent"
            repo.sendUploadChunk(uploadId, offset, buffer.copyOf(read))
                .getOrElse { return it.message ?: "Upload failed" }
            offset += read
            set(key) { it.copy(sent = offset) }
        }
        return null
    }

    /** Drops the laptop's half-written file; [error] says why. */
    private fun failUpload(key: String, error: String): String {
        uploadIds.remove(key)?.let(repo::cancelUpload)
        return error
    }

    private fun set(key: String, change: (Attachment) -> Attachment) {
        list.update { items -> items.map { if (it.key == key) change(it) else it } }
    }

    private fun failed(key: String, name: String, size: Long, error: String) =
        Attachment(key, name, size, state = Attachment.State.Failed, error = error)

    private companion object {
        const val CANT_READ = "Can't read this file"
    }
}

/** Reads up to [want] bytes of [stream] into [buffer]; fewer only at the stream's end. */
private fun readFully(stream: InputStream, buffer: ByteArray, want: Int): Int {
    var read = 0
    while (read < want) {
        val n = stream.read(buffer, read, want - read)
        if (n < 0) break
        read += n
    }
    return read
}

/** [text] with laptop [path] added at its end, quoted when it holds a space, then a space. */
internal fun withPath(text: String, path: String): String {
    val token = pathToken(path)
    return when {
        text.isEmpty() -> "$token "
        text.last().isWhitespace() -> "$text$token "
        else -> "$text $token "
    }
}

/** [text] without laptop [path] and the space after it; as it was when the path is not in it. */
internal fun withoutPath(text: String, path: String): String {
    val token = pathToken(path)
    val at = text.indexOf(token)
    if (at < 0) return text
    val end = (at + token.length).let { if (it < text.length && text[it] == ' ') it + 1 else it }
    return text.removeRange(at, end)
}

private fun pathToken(path: String): String = if (' ' in path) "\"$path\"" else path
