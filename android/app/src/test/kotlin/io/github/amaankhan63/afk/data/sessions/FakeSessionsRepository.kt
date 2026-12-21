package io.github.amaankhan63.afk.data.sessions

import io.github.amaankhan63.afk.data.connection.ConnectionState
import io.github.amaankhan63.afk.data.protocol.AfkError
import io.github.amaankhan63.afk.data.protocol.ClientMessage
import io.github.amaankhan63.afk.data.protocol.DaemonSettings
import io.github.amaankhan63.afk.data.protocol.DaemonSettingsPatch
import io.github.amaankhan63.afk.data.protocol.ServerMessage
import io.github.amaankhan63.afk.data.protocol.ServerMessage.FsDirs
import io.github.amaankhan63.afk.data.protocol.Session
import io.github.amaankhan63.afk.data.protocol.SessionKind
import io.github.amaankhan63.afk.data.protocol.SlashCommand
import io.github.amaankhan63.afk.data.protocol.Stats
import io.github.amaankhan63.afk.data.protocol.Strip
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onSubscription

/**
 * Plays the repository by hand: tests set its flows, push pty and chat updates, and script the
 * replies of its requests (success by default). Every request and message is recorded in order.
 */
class FakeSessionsRepository : SessionsRepository {
    override val connection = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val sessions = MutableStateFlow<List<Session>>(emptyList())
    override val workingSince = MutableStateFlow<Map<String, Instant>>(emptyMap())
    override val stats = MutableStateFlow<Stats?>(null)
    override val daemonSettings = MutableStateFlow<DaemonSettings?>(null)
    override val notifications =
        MutableSharedFlow<ServerMessage.Notify>(extraBufferCapacity = Int.MAX_VALUE)

    data class Create(
        val cwd: String,
        val kind: SessionKind,
        val args: List<String>,
        val name: String?,
        val prompt: String?
    )

    data class Answer(
        val id: String,
        val pendingId: String,
        val choices: List<Int>?,
        val text: String?,
        val decision: String?,
        val answers: List<ClientMessage.AnswerItem>? = null
    )

    val created = mutableListOf<Create>()
    val killed = mutableListOf<String>()
    val resumed = mutableListOf<String>()
    val renamed = mutableListOf<Pair<String, String>>()
    val answers = mutableListOf<Answer>()
    val listedDirs = mutableListOf<String?>()
    val settingsPatches = mutableListOf<DaemonSettingsPatch>()
    val ptyInputs = mutableListOf<Pair<String, ByteArray>>()
    val ptyResizes = mutableListOf<Triple<String, Int, Int>>()

    /** The bytes of the last [ptyInput], if any. */
    val lastInput: ByteArray? get() = ptyInputs.lastOrNull()?.second

    /** Every terminal subscription [pty] made, in order: session id, cols, rows. */
    val ptySubscriptions = mutableListOf<Triple<String, Int, Int>>()

    var createResult: Result<String> = Result.success("s_new")
    var killResult: Result<Unit> = Result.success(Unit)
    var resumeResult: Result<String> = Result.success("s_resumed")
    var renameResult: Result<Unit> = Result.success(Unit)
    var answerResult: Result<Unit> = Result.success(Unit)
    var listDirsResult: Result<ServerMessage.FsDirs> =
        Result.success(ServerMessage.FsDirs(id = "r1", dirs = emptyList(), recent = emptyList()))
    var settingsResult: Result<DaemonSettings> = Result.success(DaemonSettings())
    var stopResult: Result<Unit> = Result.success(Unit)

    /** How many times [stopDaemon] was asked. */
    var stops = 0

    /**
     * When true, each [listDirs] waits for its reply in [dirsReply] instead of answering
     * [listDirsResult], so a test can answer listings late and out of order.
     */
    var holdListDirs = false
    private val heldDirs = mutableMapOf<String?, CompletableDeferred<Result<FsDirs>>>()

    /** The reply the held [listDirs] of [path] waits for; complete it to answer. */
    fun dirsReply(path: String?): CompletableDeferred<Result<FsDirs>> =
        heldDirs.getOrPut(path) { CompletableDeferred() }

    /** When set, each [setDaemonSettings] waits for this reply instead of [settingsResult]. */
    var settingsReply: CompletableDeferred<Result<DaemonSettings>>? = null

    /** When set, each [createSession] waits for this reply instead of [createResult]. */
    var createReply: CompletableDeferred<Result<String>>? = null

    /** When set, each [resumeSession] waits for this reply instead of [resumeResult]. */
    var resumeReply: CompletableDeferred<Result<String>>? = null

    /** When set, every subscription [pty] makes fails with it, as when the daemon refuses one. */
    var ptyFailure: AfkError? = null

    /**
     * When set, every subscription [chat] makes fails with it: an [AfkError] as when the daemon
     * refuses one, anything else as a bug would.
     */
    var chatFailure: Throwable? = null

    /** How many subscriptions [chat] has made, failed ones included. */
    var chatSubscriptions = 0

    private val strips = mutableMapOf<String, MutableStateFlow<Strip?>>()
    private val ptys = mutableMapOf<String, MutableSharedFlow<PtyFrame>>()
    private val chats = mutableMapOf<Pair<String, String>, MutableSharedFlow<ChatUpdate>>()

    /** What collectors of session [id]'s terminal receive while connected; it never completes. */
    fun ptyFrames(id: String): MutableSharedFlow<PtyFrame> =
        ptys.getOrPut(id) { MutableSharedFlow(extraBufferCapacity = Int.MAX_VALUE) }

    /** What collectors of thread [threadId] of session [id] receive; it never completes. */
    fun chatUpdates(id: String, threadId: String = "main"): MutableSharedFlow<ChatUpdate> =
        chats.getOrPut(id to threadId) { MutableSharedFlow(extraBufferCapacity = Int.MAX_VALUE) }

    override fun session(id: String): Flow<Session?> =
        sessions.map { list -> list.find { it.id == id } }

    override fun strip(id: String): MutableStateFlow<Strip?> =
        strips.getOrPut(id) { MutableStateFlow(null) }

    /**
     * Subscribes like the real repository: whenever [connection] is up, again after every
     * reconnect, relaying [ptyFrames] meanwhile.
     */
    override fun pty(id: String, cols: Int, rows: Int): Flow<PtyFrame> = channelFlow {
        connection
            .map { it is ConnectionState.Connected }
            .distinctUntilChanged()
            .collectLatest { connected ->
                if (!connected) return@collectLatest
                ptyFailure?.let { throw it }
                ptyFrames(id)
                    .onSubscription { ptySubscriptions += Triple(id, cols, rows) }
                    .collect { send(it) }
            }
    }

    /** The limit each chat subscription asked for, in order. */
    val chatLimits = mutableListOf<Int?>()

    override fun chat(id: String, threadId: String, limit: Int?): Flow<ChatUpdate> = flow {
        chatSubscriptions++
        chatLimits += limit
        chatFailure?.let { throw it }
        emitAll(chatUpdates(id, threadId))
    }

    override fun ptyInput(id: String, bytes: ByteArray) {
        ptyInputs += id to bytes
    }

    /** Recorded as one input, the text with its Enter, though the real one sends two. */
    override fun typeLine(id: String, text: String) {
        ptyInputs += id to (text + "\r").toByteArray(Charsets.UTF_8)
    }

    override fun ptyResize(id: String, cols: Int, rows: Int) {
        ptyResizes += Triple(id, cols, rows)
    }

    override suspend fun createSession(
        cwd: String,
        kind: SessionKind,
        args: List<String>,
        name: String?,
        prompt: String?
    ): Result<String> {
        created += Create(cwd, kind, args, name, prompt)
        return createReply?.await() ?: createResult
    }

    override suspend fun killSession(id: String): Result<Unit> {
        killed += id
        return killResult
    }

    override suspend fun resumeSession(id: String): Result<String> {
        resumed += id
        return resumeReply?.await() ?: resumeResult
    }

    override suspend fun renameSession(id: String, name: String): Result<Unit> {
        renamed += id to name
        return renameResult
    }

    override suspend fun answerPending(
        id: String,
        pendingId: String,
        choices: List<Int>?,
        text: String?,
        decision: String?,
        answers: List<ClientMessage.AnswerItem>?
    ): Result<Unit> {
        this.answers += Answer(id, pendingId, choices, text, decision, answers)
        return answerResult
    }

    var commandsResult: Result<List<SlashCommand>> = Result.success(emptyList())

    /** How many times [listCommands] was asked. */
    var commandLists = 0

    /** Each `chat.older` asked: the thread, `before` and `limit`. */
    val olderRequests = mutableListOf<Triple<String, Int, Int>>()

    /** What `chat.older` answers; by default, nothing older. */
    var olderResult: (before: Int, limit: Int) -> Result<ChatUpdate.Page> =
        { _, _ -> Result.success(ChatUpdate.Page(emptyList(), 0)) }

    override suspend fun chatOlder(
        id: String,
        threadId: String,
        before: Int,
        limit: Int
    ): Result<ChatUpdate.Page> {
        olderRequests += Triple(threadId, before, limit)
        return olderResult(before, limit)
    }

    override suspend fun listCommands(id: String): Result<List<SlashCommand>> {
        commandLists++
        return commandsResult
    }

    /** What [beginUpload] answers; by default an upload into `C:\up\<name>`. */
    var beginUploadResult: (name: String, size: Long) -> Result<ServerMessage.UploadReady> =
        { name, _ -> Result.success(ServerMessage.UploadReady("r", "u_$name", "C:\\up\\$name")) }

    /** Answers each chunk; by default the bytes so far. A failure fails the upload. */
    var chunkResult: (uploadId: String, offset: Long, bytes: ByteArray) -> Result<Long> =
        { _, offset, bytes -> Result.success(offset + bytes.size) }

    /** While set, each chunk waits for it before it is answered. */
    var chunkGate: CompletableDeferred<Unit>? = null

    /** Every upload begun, as (session id, name, size). */
    val uploadsBegun = mutableListOf<Triple<String, String, Long>>()

    /** Every chunk sent, as (upload id, offset, bytes). */
    val chunksSent = mutableListOf<Triple<String, Long, ByteArray>>()

    /** Every upload cancelled. */
    val uploadsCancelled = mutableListOf<String>()

    override suspend fun beginUpload(
        id: String,
        name: String,
        size: Long
    ): Result<ServerMessage.UploadReady> {
        uploadsBegun += Triple(id, name, size)
        return beginUploadResult(name, size)
    }

    override suspend fun sendUploadChunk(
        uploadId: String,
        offset: Long,
        bytes: ByteArray
    ): Result<Long> {
        chunksSent += Triple(uploadId, offset, bytes)
        chunkGate?.await()
        return chunkResult(uploadId, offset, bytes)
    }

    override fun cancelUpload(uploadId: String) {
        uploadsCancelled += uploadId
    }

    override suspend fun listDirs(path: String?): Result<ServerMessage.FsDirs> {
        listedDirs += path
        return if (holdListDirs) dirsReply(path).await() else listDirsResult
    }

    override suspend fun setDaemonSettings(patch: DaemonSettingsPatch): Result<DaemonSettings> {
        settingsPatches += patch
        return settingsReply?.await() ?: settingsResult
    }

    override suspend fun stopDaemon(): Result<Unit> {
        stops++
        return stopResult
    }
}
