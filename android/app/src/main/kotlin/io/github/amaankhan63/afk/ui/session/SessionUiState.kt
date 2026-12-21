package io.github.amaankhan63.afk.ui.session

import io.github.amaankhan63.afk.data.connection.ConnectionState
import io.github.amaankhan63.afk.data.protocol.Pending
import io.github.amaankhan63.afk.data.protocol.Session
import io.github.amaankhan63.afk.data.protocol.SessionKind
import io.github.amaankhan63.afk.data.protocol.SessionState
import io.github.amaankhan63.afk.data.protocol.Stats
import io.github.amaankhan63.afk.data.protocol.Strip
import io.github.amaankhan63.afk.ui.util.relativeTime
import java.time.Instant

enum class SessionTab { Terminal, Chat }

/**
 * What the session screen shows. [chips] are the strip's chips Settings picked, in order;
 * [workingSince] is when the session was first seen working, while it is.
 */
data class SessionUiState(
    val session: Session? = null,
    val strip: Strip? = null,
    val stats: Stats? = null,
    val chips: List<StripChip> = DEFAULT_STRIP_CHIPS,
    val tab: SessionTab = SessionTab.Terminal,
    val composer: String = "",
    val connection: ConnectionState,
    val workingSince: Instant? = null,
    /** The answers so far to several questions asked together. */
    val steps: StepsState? = null
) {
    /** The strip's chips that have a value, as text; none, which hides the strip, in a shell. */
    val shownChips: List<String> =
        if (session == null || session.kind == SessionKind.shell) {
            emptyList()
        } else {
            chips.mapNotNull { StripChips.render(it, strip, stats) }
        }

    /**
     * While a question waits for a typed answer the composer answers it, and while another prompt
     * waits it sends nothing; otherwise, on the Chat tab of an agent session it talks to the agent,
     * and elsewhere it types.
     */
    val composerPlaceholder: String = when {
        session?.severalQuestions() != null -> session.severalQuestions()
            ?.let { stepPlaceholder(it, steps) }
            .orEmpty()

        session?.textQuestion() != null -> "Your answer…"

        session?.pending != null -> answerPromptHint(tab)

        tab == SessionTab.Chat && session != null && session.kind != SessionKind.shell ->
            "Message ${agentName(session.kind)}…"

        else -> "Type, then send as a line…"
    }
}

/**
 * Whether the composer's text can answer this question: it takes typed text and a single answer.
 * The daemon refuses free text on a multi-select question.
 */
internal val Pending.Question.takesText: Boolean get() = allowsText && !multiSelect

/**
 * What the composer says while a prompt waits that its text cannot answer: a question without a
 * typed answer, or a permission. On the Chat tab the prompt's card is above it; on the Terminal
 * tab, the prompt itself.
 */
internal fun answerPromptHint(tab: SessionTab): String =
    if (tab == SessionTab.Chat) "Answer the card above" else "Answer the prompt above"

/** The session's pending question when the composer's text answers it, else null. */
internal fun Session.textQuestion(): Pending.Question? =
    (pending as? Pending.Question)?.takeIf { it.takesText && !it.several }

/** The session's pending question when it comes with others, answered step by step. */
internal fun Session.severalQuestions(): Pending.Question? =
    (pending as? Pending.Question)?.takeIf { it.several }

/**
 * What the composer says while several questions wait: the question shown takes a typed answer,
 * by its name; otherwise the card answers them.
 */
internal fun stepPlaceholder(question: Pending.Question, steps: StepsState?): String {
    val state = steps?.takeIf { it.pendingId == question.id }
    val step = state?.step ?: 0
    val item = question.items.getOrNull(step)
    return when {
        state?.sent == true || item == null -> "Answer the questions above"
        item.takesText -> "Your answer to \"${stepName(question.items, step)}\"…"
        else -> "Answer the questions above"
    }
}

/**
 * The session's agent and state, `Claude · needs your input`; a working session's time counts
 * from [workingSince] to [now].
 */
internal fun sessionSubtitle(session: Session, workingSince: Instant?, now: Instant): String {
    val since = workingSince?.let { " · ${relativeTime(it, now)}" }.orEmpty()
    val state = when (session.state) {
        SessionState.needs_input -> "needs your input"
        SessionState.finished -> "finished"
        SessionState.working -> "working$since"
        SessionState.idle -> "idle"
        SessionState.ended -> "ended"
    }
    return "${agentName(session.kind)} · $state"
}

internal fun agentName(kind: SessionKind): String = when (kind) {
    SessionKind.claude -> "Claude"
    SessionKind.codex -> "Codex"
    SessionKind.shell -> "Shell"
}
