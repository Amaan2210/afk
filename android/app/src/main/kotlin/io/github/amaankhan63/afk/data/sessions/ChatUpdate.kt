package io.github.amaankhan63.afk.data.sessions

import io.github.amaankhan63.afk.data.protocol.ChatEvent
import io.github.amaankhan63.afk.data.protocol.ServerMessage

/** One update of a chat thread. */
sealed interface ChatUpdate {
    /**
     * The thread so far, or its latest events, the first at position [start]; replaces every
     * event shown before.
     */
    data class Snapshot(val events: List<ChatEvent>, val start: Int = 0) : ChatUpdate

    /**
     * A new event, or a newer version of the event with the same `id` (an upsert), at position
     * [index] of the thread; null from a laptop that does not say.
     */
    data class Event(val event: ChatEvent, val index: Int? = null) : ChatUpdate

    /** Older events, the first at position [start], fetched as the reader scrolls back. */
    data class Page(val events: List<ChatEvent>, val start: Int) : ChatUpdate
}

/** This message as an update of thread [threadId] of [sessionId]; null if it is not one. */
internal fun ServerMessage.chatUpdateOf(sessionId: String, threadId: String): ChatUpdate? {
    val thread = sessionId to threadId
    return when {
        this is ServerMessage.ChatSnapshot && (this.sessionId to this.threadId) == thread ->
            ChatUpdate.Snapshot(events, start)

        this is ServerMessage.ChatEventMsg && (this.sessionId to this.threadId) == thread ->
            ChatUpdate.Event(event, index)

        else -> null
    }
}
