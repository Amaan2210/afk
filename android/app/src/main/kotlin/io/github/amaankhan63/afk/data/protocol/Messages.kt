package io.github.amaankhan63.afk.data.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Daemon to client messages. `Unknown` stands for any type this app does not know. */
@Serializable(with = ServerMessageSerializer::class)
sealed interface ServerMessage {
    @Serializable
    @SerialName("hello")
    data class Hello(val protocol: Int, val daemon: DaemonInfo, val device: DeviceInfo) :
        ServerMessage

    @Serializable
    @SerialName("ack")
    data class Ack(val id: String, val sessionId: String? = null) : ServerMessage

    @Serializable
    @SerialName("error")
    data class Error(val id: String? = null, val code: String, val message: String) : ServerMessage

    @Serializable
    @SerialName("sessions.snapshot")
    data class SessionsSnapshot(val sessions: List<Session>) : ServerMessage

    @Serializable
    @SerialName("session.updated")
    data class SessionUpdated(val session: Session) : ServerMessage

    @Serializable
    @SerialName("session.removed")
    data class SessionRemoved(val sessionId: String) : ServerMessage

    /** `stats` carries the [Stats] fields inline. */
    @Serializable
    @SerialName("stats")
    data class StatsMsg(
        val at: String,
        val ramUsedBytes: Long,
        val ramTotalBytes: Long,
        val cpuPercent: Double,
        val keepAwakeActive: Boolean,
        val battery: Battery? = null
    ) : ServerMessage {
        fun toStats(): Stats =
            Stats(at, ramUsedBytes, ramTotalBytes, cpuPercent, keepAwakeActive, battery)
    }

    @Serializable
    @SerialName("daemon.settings")
    data class DaemonSettingsMsg(val id: String? = null, val settings: DaemonSettings) :
        ServerMessage

    @Serializable
    @SerialName("pty.snapshot")
    data class PtySnapshot(val sessionId: String, val cols: Int, val rows: Int, val data: String) :
        ServerMessage

    @Serializable
    @SerialName("pty.data")
    data class PtyData(val sessionId: String, val data: String) : ServerMessage

    @Serializable
    @SerialName("pty.resized")
    data class PtyResized(val sessionId: String, val cols: Int, val rows: Int) : ServerMessage

    /** [start]: the position of the first event in the thread; the ones before were left out. */
    @Serializable
    @SerialName("chat.snapshot")
    data class ChatSnapshot(
        val sessionId: String,
        val threadId: String,
        val events: List<ChatEvent>,
        val start: Int = 0
    ) : ServerMessage

    /** [index]: the event's position in the thread; an older laptop does not say it. */
    @Serializable
    @SerialName("chat.event")
    data class ChatEventMsg(
        val sessionId: String,
        val threadId: String,
        val event: ChatEvent,
        val index: Int? = null
    ) : ServerMessage

    /** Events a snapshot left out, the first at position [start]; answers `chat.older`. */
    @Serializable
    @SerialName("chat.page")
    data class ChatPage(
        val id: String,
        val sessionId: String,
        val threadId: String,
        val events: List<ChatEvent>,
        val start: Int
    ) : ServerMessage

    @Serializable
    @SerialName("strip.update")
    data class StripUpdate(val sessionId: String, val strip: Strip) : ServerMessage

    @Serializable
    @SerialName("notify")
    data class Notify(
        val event: String,
        val sessionId: String,
        val sessionName: String,
        val title: String,
        val body: String,
        val pending: Pending? = null
    ) : ServerMessage

    @Serializable
    @SerialName("fs.dirs")
    data class FsDirs(
        val id: String,
        val path: String? = null,
        val parent: String? = null,
        val dirs: List<DirEntry>,
        val recent: List<String>
    ) : ServerMessage

    @Serializable
    @SerialName("commands")
    data class Commands(val id: String, val commands: List<SlashCommand>) : ServerMessage

    /** An upload has begun: its id, and the laptop path the file has once complete. */
    @Serializable
    @SerialName("upload.ready")
    data class UploadReady(val id: String, val uploadId: String, val path: String) : ServerMessage

    /** The bytes of an upload the laptop has written so far. */
    @Serializable
    @SerialName("upload.received")
    data class UploadReceived(val id: String, val uploadId: String, val received: Long) :
        ServerMessage

    /** Any message whose `type` this app does not know. */
    @Serializable
    data class Unknown(val type: String) : ServerMessage
}

/** Client to daemon messages; the `type` discriminator is written first. */
@Serializable
sealed interface ClientMessage {
    @Serializable
    @SerialName("auth")
    data class Auth(val token: String, val protocol: Int = 1, val client: ClientInfo) :
        ClientMessage

    @Serializable
    @SerialName("session.create")
    data class SessionCreate(
        val id: String,
        val cwd: String,
        val kind: SessionKind,
        val args: List<String>,
        val name: String? = null,
        val prompt: String? = null
    ) : ClientMessage

    @Serializable
    @SerialName("session.kill")
    data class SessionKill(val id: String, val sessionId: String) : ClientMessage

    @Serializable
    @SerialName("session.resume")
    data class SessionResume(val id: String, val sessionId: String) : ClientMessage

    @Serializable
    @SerialName("session.rename")
    data class SessionRename(val id: String, val sessionId: String, val name: String) :
        ClientMessage

    @Serializable
    @SerialName("pty.subscribe")
    data class PtySubscribe(val id: String, val sessionId: String, val cols: Int, val rows: Int) :
        ClientMessage

    @Serializable
    @SerialName("pty.unsubscribe")
    data class PtyUnsubscribe(val sessionId: String) : ClientMessage

    @Serializable
    @SerialName("pty.input")
    data class PtyInput(val sessionId: String, val data: String) : ClientMessage

    @Serializable
    @SerialName("pty.resize")
    data class PtyResize(val sessionId: String, val cols: Int, val rows: Int) : ClientMessage

    /** With [limit], the snapshot holds only the thread's latest [limit] events. */
    @Serializable
    @SerialName("chat.subscribe")
    data class ChatSubscribe(
        val id: String,
        val sessionId: String,
        val threadId: String = "main",
        val limit: Int? = null
    ) : ClientMessage

    /** The [limit] events before position [before] of the thread; answered with `chat.page`. */
    @Serializable
    @SerialName("chat.older")
    data class ChatOlder(
        val id: String,
        val sessionId: String,
        val threadId: String,
        val before: Int,
        val limit: Int
    ) : ClientMessage

    @Serializable
    @SerialName("chat.unsubscribe")
    data class ChatUnsubscribe(val sessionId: String, val threadId: String? = null) : ClientMessage

    /**
     * [decision] is `allow`, `allow_always` or `deny`. A question asked with others is answered
     * through [answers], one per question, in order.
     */
    @Serializable
    @SerialName("pending.answer")
    data class PendingAnswer(
        val id: String,
        val sessionId: String,
        val pendingId: String,
        val choiceIndices: List<Int>? = null,
        val text: String? = null,
        val decision: String? = null,
        val answers: List<AnswerItem>? = null
    ) : ClientMessage

    /** The answer to one of several questions: options picked, or typed [text]. */
    @Serializable
    data class AnswerItem(val choiceIndices: List<Int>? = null, val text: String? = null)

    @Serializable
    @SerialName("commands.list")
    data class CommandsList(val id: String, val sessionId: String) : ClientMessage

    @Serializable
    @SerialName("upload.begin")
    data class UploadBegin(
        val id: String,
        val sessionId: String,
        val name: String,
        val size: Long
    ) : ClientMessage

    /** [data] is base64 of the file's bytes from [offset]. */
    @Serializable
    @SerialName("upload.chunk")
    data class UploadChunk(
        val id: String,
        val uploadId: String,
        val offset: Long,
        val data: String
    ) : ClientMessage

    @Serializable
    @SerialName("upload.cancel")
    data class UploadCancel(val uploadId: String) : ClientMessage

    @Serializable
    @SerialName("fs.listDirs")
    data class FsListDirs(val id: String, val path: String? = null) : ClientMessage

    @Serializable
    @SerialName("daemon.settings.get")
    data class DaemonSettingsGet(val id: String) : ClientMessage

    @Serializable
    @SerialName("daemon.settings.set")
    data class DaemonSettingsSet(val id: String, val settings: DaemonSettingsPatch) : ClientMessage

    /** Unpairs this phone, ends every session and stops the daemon. */
    @Serializable
    @SerialName("daemon.stop")
    data class DaemonStop(val id: String) : ClientMessage

    // The three device.* messages are CLI-only (local token); kept so the models mirror the whole protocol.
    @Serializable
    @SerialName("device.add")
    data class DeviceAdd(val id: String, val name: String) : ClientMessage

    @Serializable
    @SerialName("device.list")
    data class DeviceList(val id: String) : ClientMessage

    @Serializable
    @SerialName("device.remove")
    data class DeviceRemove(val id: String, val deviceId: String) : ClientMessage
}
