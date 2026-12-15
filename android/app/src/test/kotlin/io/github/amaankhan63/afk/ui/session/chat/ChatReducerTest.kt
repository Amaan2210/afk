package io.github.amaankhan63.afk.ui.session.chat

import io.github.amaankhan63.afk.data.protocol.ChatEvent
import io.github.amaankhan63.afk.data.protocol.ChatKind
import io.github.amaankhan63.afk.data.protocol.ToolInfo
import io.github.amaankhan63.afk.data.protocol.ToolStatus
import io.github.amaankhan63.afk.data.sessions.ChatUpdate
import io.github.amaankhan63.afk.data.sessions.chatEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ChatReducerTest {
    private fun tool(id: String, status: ToolStatus) = ChatEvent(
        id = id,
        threadId = "main",
        at = "2026-10-30T10:00:00.000Z",
        kind = ChatKind.tool,
        tool = ToolInfo(name = "Grep", summary = "\"session\" in src/", status = status)
    )

    /** [current] folded with [update], as a whole thread. */
    private fun apply(current: List<ChatEvent>, update: ChatUpdate): List<ChatEvent> =
        ChatReducer.apply(ChatWindow(current), update).events

    private fun window(start: Int, vararg ids: String) =
        ChatWindow(ids.map { chatEvent(it) }, start)

    @Test fun eventUpsertsById() {
        val a = tool("t1", status = ToolStatus.running)
        val b = a.copy(tool = a.tool!!.copy(status = ToolStatus.ok))
        assertEquals(listOf(b), apply(listOf(a), ChatUpdate.Event(b)))
    }

    @Test fun upsertKeepsThePlace() {
        val running = tool("t1", status = ToolStatus.running)
        val done = tool("t1", status = ToolStatus.error)
        val before = listOf(chatEvent("e1"), running, chatEvent("e2"))
        val after = apply(before, ChatUpdate.Event(done))
        assertEquals(listOf(chatEvent("e1"), done, chatEvent("e2")), after)
        assertEquals(listOf(chatEvent("e1"), running, chatEvent("e2")), before)
    }

    @Test fun newEventAppends() {
        assertEquals(
            listOf(chatEvent("e1"), chatEvent("e2")),
            apply(listOf(chatEvent("e1")), ChatUpdate.Event(chatEvent("e2")))
        )
    }

    @Test fun snapshotReplaces() {
        val current = listOf(chatEvent("e1"), chatEvent("e2"))
        val snapshot = listOf(chatEvent("e3"))
        assertEquals(snapshot, apply(current, ChatUpdate.Snapshot(snapshot)))
        assertEquals(emptyList<ChatEvent>(), apply(current, ChatUpdate.Snapshot(emptyList())))
        assertEquals(
            window(7, "e9"),
            ChatReducer.apply(window(0, "e1"), ChatUpdate.Snapshot(listOf(chatEvent("e9")), 7))
        )
    }

    @Test fun unchangedWindowIsTheSameInstance() {
        val current = window(0, "e1", "e2")
        assertSame(current, ChatReducer.apply(current, ChatUpdate.Event(chatEvent("e2"))))
        assertSame(
            current,
            ChatReducer.apply(current, ChatUpdate.Snapshot(current.events.toList()))
        )
    }

    @Test fun anEventBeforeTheWindowWaitsForItsPage() {
        val current = window(5, "e5", "e6")
        assertSame(current, ChatReducer.apply(current, ChatUpdate.Event(chatEvent("e2"), 2)))
        assertEquals(
            window(5, "e5", "e6", "e7"),
            ChatReducer.apply(current, ChatUpdate.Event(chatEvent("e7"), 7))
        )
    }

    @Test fun aPageGoesInFrontOnlyWhenItEndsWhereTheWindowStarts() {
        val current = window(3, "e3", "e4")
        val page = ChatUpdate.Page(listOf(chatEvent("e1"), chatEvent("e2")), 1)
        assertEquals(window(1, "e1", "e2", "e3", "e4"), ChatReducer.apply(current, page))
        // Fetched twice: the second goes nowhere.
        val whole = window(1, "e1", "e2", "e3", "e4")
        assertSame(whole, ChatReducer.apply(whole, page))
        assertSame(current, ChatReducer.apply(current, ChatUpdate.Page(listOf(chatEvent("x")), 0)))
    }

    @Test fun aSnapshotAfterAReconnectKeepsTheOlderEventsFetched() {
        val current = window(1, "e1", "e2", "e3", "e4")
        val latest = listOf(chatEvent("e3"), chatEvent("e4"), chatEvent("e5"))
        val again = ChatUpdate.Snapshot(latest, 3)
        assertEquals(window(1, "e1", "e2", "e3", "e4", "e5"), ChatReducer.apply(current, again))
        // Another file: its events replace the old ones.
        val other = ChatUpdate.Snapshot(listOf(chatEvent("n1")), 3)
        assertEquals(window(3, "n1"), ChatReducer.apply(current, other))
    }
}
