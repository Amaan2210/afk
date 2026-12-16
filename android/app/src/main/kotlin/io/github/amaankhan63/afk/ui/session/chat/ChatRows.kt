package io.github.amaankhan63.afk.ui.session.chat

import io.github.amaankhan63.afk.data.protocol.BackgroundKind
import io.github.amaankhan63.afk.data.protocol.ChatEvent
import io.github.amaankhan63.afk.data.protocol.ChatKind
import io.github.amaankhan63.afk.data.protocol.Session
import io.github.amaankhan63.afk.data.protocol.SessionState
import io.github.amaankhan63.afk.data.protocol.ToolStatus

/** One row of the Chat tab's list: an event, or a run of tool calls folded into one row. */
sealed interface ChatRow {
    /** Stable while the row grows, for the list's keys and the opened rows. */
    val key: String

    data class Single(val event: ChatEvent) : ChatRow {
        override val key: String get() = event.id
    }

    /** Two or more tool calls in a row; keyed by the first, so the key holds as the run grows. */
    data class Tools(val events: List<ChatEvent>) : ChatRow {
        override val key: String get() = TOOLS_KEY_PREFIX + events.first().id
    }
}

private const val TOOLS_KEY_PREFIX = "tools:"

/** The names a folded run lists before "…". */
private const val NAMES_SHOWN = 3

/**
 * [events] as rows: each run of two or more tool calls folds into one [ChatRow.Tools]. Dropped
 * events, of a branch the user replaced, are left out.
 */
internal fun chatRows(events: List<ChatEvent>): List<ChatRow> {
    val rows = mutableListOf<ChatRow>()
    val run = mutableListOf<ChatEvent>()
    fun endRun() {
        when (run.size) {
            0 -> Unit
            1 -> rows += ChatRow.Single(run.single())
            else -> rows += ChatRow.Tools(run.toList())
        }
        run.clear()
    }
    for (event in events) {
        if (event.dropped) continue
        if (event.kind == ChatKind.tool && event.tool != null) {
            run += event
        } else {
            endRun()
            rows += ChatRow.Single(event)
        }
    }
    endRun()
    return rows
}

/** A folded run's line: `5 tools · Bash, Write, Read…`, names once each, in first-use order. */
internal fun toolsSummary(events: List<ChatEvent>): String {
    val names = events.mapNotNull { it.tool?.name }.distinct()
    val shown = names.take(NAMES_SHOWN).joinToString(", ")
    val more = if (names.size > NAMES_SHOWN) "…" else ""
    return "${events.size} tools · $shown$more"
}

/** A folded run's status: running while any call runs, then an error if any failed. */
internal fun toolsStatus(events: List<ChatEvent>): ToolStatus {
    val statuses = events.mapNotNull { it.tool?.status }
    return when {
        ToolStatus.running in statuses -> ToolStatus.running
        ToolStatus.error in statuses -> ToolStatus.error
        else -> ToolStatus.ok
    }
}

/**
 * What the agent is doing, for the line under the chat while [session] works: the tool call it is
 * running (the last event, still running), the background agents it waits for once it has
 * answered, its sub-agents, or thinking. Null unless working.
 */
internal fun activityLine(session: Session?, events: List<ChatEvent>?): String? {
    if (session == null || session.state != SessionState.working) return null
    val last = events?.lastOrNull { !it.dropped }
    val tool = last?.tool
    val waitingFor = session.background.count { it.kind == BackgroundKind.agent }
    return when {
        tool != null && tool.status == ToolStatus.running -> buildString {
            append("Running ").append(tool.name)
            if (tool.summary.isNotBlank()) append(": ").append(tool.summary)
        }

        // Claude answered and holds the turn open until its background agents finish.
        waitingFor > 0 && last?.kind == ChatKind.assistant ->
            if (waitingFor == 1) {
                "Waiting for 1 background agent"
            } else {
                "Waiting for $waitingFor background agents"
            }

        session.subagentsRunning == 1 -> "1 sub-agent working"

        session.subagentsRunning > 1 -> "${session.subagentsRunning} sub-agents working"

        else -> "Thinking…"
    }
}
