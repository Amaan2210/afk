package io.github.amaankhan63.afk.data.protocol

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator

// Shared types of AFK protocol v1 (protocol/protocol.md). Enum entries keep the lowercase wire names.

@Serializable
enum class SessionKind { shell, claude, codex }

@Serializable
enum class SessionState { idle, working, needs_input, finished, ended }

@Serializable
data class Session(
    val id: String,
    val name: String,
    val cwd: String,
    val kind: SessionKind,
    val state: SessionState,
    val createdAt: String,
    val lastActivityAt: String,
    val endedAt: String? = null,
    val exitCode: Int? = null,
    val gitBranch: String? = null,
    val agentSessionId: String? = null,
    val lastMessage: String? = null,
    /** True while the agent runs without asking permission (Claude's bypass mode, Codex's yolo). */
    val skipsPermissions: Boolean = false,
    val subagentsRunning: Int = 0,
    val pending: Pending? = null,
    /** The shells and agents Claude left running in the background, oldest first. */
    val background: List<BackgroundTask> = emptyList()
)

/** A shell or agent running in the background; [label] is its description, else its command. */
@Serializable
data class BackgroundTask(
    val id: String,
    val kind: BackgroundKind,
    val label: String,
    val startedAt: String
)

@Serializable
enum class BackgroundKind { shell, agent }

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("kind")
sealed interface Pending {
    /**
     * A question, with the questions asked with it in [more]: all are answered together, in one
     * `pending.answer` with `answers`. [header] is a short name for it, such as "Auth".
     */
    @Serializable
    @SerialName("question")
    data class Question(
        val id: String,
        val text: String,
        val multiSelect: Boolean,
        val allowsText: Boolean,
        val options: List<Option>,
        val header: String? = null,
        val more: List<QuestionItem>? = null
    ) : Pending {
        /** This question and the ones asked with it, in order. */
        val items: List<QuestionItem>
            get() = listOf(QuestionItem(header, text, multiSelect, allowsText, options)) +
                more.orEmpty()

        /** Whether it comes with other questions, answered as one. */
        val several: Boolean get() = !more.isNullOrEmpty()
    }

    /** One of the questions a [Question] asks. */
    @Serializable
    data class QuestionItem(
        val header: String? = null,
        val text: String,
        val multiSelect: Boolean,
        val allowsText: Boolean,
        val options: List<Option>
    )

    @Serializable
    data class Option(
        val label: String,
        val description: String? = null,
        val recommended: Boolean = false
    )

    @Serializable
    @SerialName("permission")
    data class Permission(
        val id: String,
        val tool: String,
        val summary: String,
        /** Why the agent asks, in its words: Codex says what its command is for. */
        val detail: String? = null
    ) : Pending
}

@Serializable
enum class ChatKind { user, assistant, tool, subagent, question, permission, turn }

@Serializable
enum class ToolStatus { running, ok, error }

@Serializable
enum class SubagentStatus { running, done, error }

@Serializable
data class ToolInfo(
    val name: String,
    val summary: String,
    val status: ToolStatus,
    val input: String? = null,
    val result: String? = null
)

@Serializable
data class SubagentInfo(
    val threadId: String,
    val name: String,
    val task: String,
    val status: SubagentStatus,
    val toolUses: Int
)

/** [phase] is `"start"` or `"end"`. */
@Serializable
data class TurnInfo(val phase: String)

/** [dropped]: on a branch the user replaced, as a message cancelled and sent again; not shown. */
@Serializable
data class ChatEvent(
    val id: String,
    val threadId: String,
    val at: String,
    val kind: ChatKind,
    val text: String? = null,
    val tool: ToolInfo? = null,
    val subagent: SubagentInfo? = null,
    val pending: Pending? = null,
    val turn: TurnInfo? = null,
    /** What a slash command the user ran printed, on that command's `user` event. */
    val output: String? = null,
    /** On a `user` event another Claude session sent, not the user: that session's name. */
    val from: String? = null,
    val dropped: Boolean = false
)

/** A slash command a session's agent offers, without its slash. */
@Serializable
data class SlashCommand(val name: String, val description: String? = null)

@Serializable
data class ModelInfo(val id: String, val name: String)

@Serializable
data class Strip(
    val at: String,
    val model: ModelInfo? = null,
    val thinking: String? = null,
    val contextUsedPct: Double? = null,
    val contextUsedTokens: Long? = null,
    val contextSize: Long? = null,
    val costUsd: Double? = null,
    val durationMs: Long? = null,
    val fiveHourPct: Double? = null,
    val sevenDayPct: Double? = null,
    val tokensIn: Long? = null,
    val tokensOut: Long? = null
)

@Serializable
data class Stats(
    val at: String,
    val ramUsedBytes: Long,
    val ramTotalBytes: Long,
    val cpuPercent: Double,
    val keepAwakeActive: Boolean,
    /** Null when the laptop has no battery or it could not be read. */
    val battery: Battery? = null
)

@Serializable
data class Battery(val percent: Int, val pluggedIn: Boolean, val charging: Boolean)

@Serializable
data class DaemonSettings(
    val keepAwake: Boolean = false,
    val keepAwakeGraceMin: Int = 10,
    val retentionHours: Int = 24,
    /** What the owner calls the laptop; null while it goes by the computer's own name. */
    val laptopName: String? = null
)

/** Wire form of `Partial<DaemonSettings>`: only the non-null fields are sent. */
@Serializable
data class DaemonSettingsPatch(
    val keepAwake: Boolean? = null,
    val keepAwakeGraceMin: Int? = null,
    val retentionHours: Int? = null,
    /** Blank gives the laptop its own name back. */
    val laptopName: String? = null
)

@Serializable
data class ClientInfo(val kind: String, val name: String)

@Serializable
data class DaemonInfo(
    val version: String,
    val hostname: String,
    val platform: String,
    val tailscaleIp: String? = null
)

@Serializable
data class DeviceInfo(val id: String, val name: String)

@Serializable
data class DirEntry(val name: String, val path: String)

/** Failure reported by the daemon (an `error` message) or raised by the client; [code] is a protocol error code. */
class AfkError(val code: String, message: String) : Exception(message)
