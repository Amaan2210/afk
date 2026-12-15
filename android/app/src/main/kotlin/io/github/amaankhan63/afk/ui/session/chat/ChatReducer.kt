package io.github.amaankhan63.afk.ui.session.chat

import io.github.amaankhan63.afk.data.protocol.ChatEvent
import io.github.amaankhan63.afk.data.sessions.ChatUpdate

/**
 * The part of a thread the phone holds: its [events] from position [start] of the thread to its
 * end. A [start] above 0 means older events are left to fetch.
 */
data class ChatWindow(val events: List<ChatEvent>, val start: Int = 0) {
    val hasOlder: Boolean get() = start > 0
}

/** Folds a thread's [ChatUpdate]s into the events the Chat tab shows, in the daemon's order. */
object ChatReducer {
    /**
     * A [ChatUpdate.Snapshot] replaces [current], except that the older events already fetched
     * stay in front of it when it carries on from them (a reconnect). A [ChatUpdate.Event]
     * replaces the event with its id where it stands, such as a tool's result replacing its
     * running row, or is appended; one before [ChatWindow.start] is left for its page to bring. A
     * [ChatUpdate.Page] goes in front when it ends where [current] starts. An update that changes
     * nothing returns [current] itself.
     */
    fun apply(current: ChatWindow, update: ChatUpdate): ChatWindow = when (update) {
        is ChatUpdate.Snapshot -> snapshot(current, update)

        is ChatUpdate.Event -> {
            val index = update.index
            if (index != null && index < current.start) {
                current
            } else {
                val events = upsert(current.events, update.event)
                if (events === current.events) current else current.copy(events = events)
            }
        }

        is ChatUpdate.Page ->
            if (update.events.isEmpty() || update.start + update.events.size != current.start) {
                current
            } else {
                ChatWindow(update.events + current.events, update.start)
            }
    }

    private fun snapshot(current: ChatWindow, update: ChatUpdate.Snapshot): ChatWindow {
        val offset = update.start - current.start
        val carriesOn = offset > 0 &&
            offset < current.events.size &&
            current.events[offset].id == update.events.firstOrNull()?.id
        val next = if (carriesOn) {
            ChatWindow(current.events.take(offset) + update.events, current.start)
        } else {
            ChatWindow(update.events, update.start)
        }
        return if (next == current) current else next
    }

    private fun upsert(current: List<ChatEvent>, event: ChatEvent): List<ChatEvent> {
        // Ids are unique in a thread, and the latest events are the ones that change.
        val index = current.indexOfLast { it.id == event.id }
        return when {
            index < 0 -> current + event
            current[index] == event -> current
            else -> current.toMutableList().also { it[index] = event }
        }
    }
}
