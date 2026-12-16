package io.github.amaankhan63.afk.ui.session.chat

import io.github.amaankhan63.afk.data.protocol.BackgroundKind
import io.github.amaankhan63.afk.data.protocol.BackgroundTask
import io.github.amaankhan63.afk.data.protocol.ChatEvent
import io.github.amaankhan63.afk.data.protocol.ChatKind
import io.github.amaankhan63.afk.data.protocol.SessionState
import io.github.amaankhan63.afk.data.protocol.ToolInfo
import io.github.amaankhan63.afk.data.protocol.ToolStatus
import io.github.amaankhan63.afk.data.sessions.session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatRowsTest {
    private fun text(id: String) = ChatEvent(id, "main", "t", ChatKind.assistant, text = id)

    private fun tool(
        id: String,
        name: String = "Bash",
        status: ToolStatus = ToolStatus.ok,
        summary: String = "ls"
    ) = ChatEvent(id, "main", "t", ChatKind.tool, tool = ToolInfo(name, summary, status))

    @Test fun runsOfTwoOrMoreToolsFoldIntoOneRow() {
        val events = listOf(
            text("a"),
            tool("t1"),
            text("b"),
            tool("t2"),
            tool("t3", "Write"),
            tool("t4")
        )
        val rows = chatRows(events)
        assertEquals(listOf("a", "t1", "b", "tools:t2"), rows.map { it.key })
        assertEquals(listOf("t2", "t3", "t4"), (rows[3] as ChatRow.Tools).events.map { it.id })
    }

    @Test fun droppedEventsAreLeftOut() {
        val cancelled = ChatEvent("u1", "main", "t", ChatKind.user, dropped = true)
        assertEquals(listOf("a"), chatRows(listOf(cancelled, text("a"))).map { it.key })
    }

    @Test fun aRunAtTheEndFoldsToo() = assertEquals(
        listOf("tools:t1"),
        chatRows(listOf(tool("t1"), tool("t2"))).map { it.key }
    )

    @Test fun summaryNamesEachToolOnce() {
        assertEquals(
            "3 tools · Bash, Write",
            toolsSummary(listOf(tool("1"), tool("2", "Write"), tool("3")))
        )
        assertEquals(
            "4 tools · Bash, Write, Read…",
            toolsSummary(
                listOf(tool("1"), tool("2", "Write"), tool("3", "Read"), tool("4", "Edit"))
            )
        )
    }

    @Test fun statusRunsThenFails() {
        val failed = tool("2", status = ToolStatus.error)
        assertEquals(ToolStatus.ok, toolsStatus(listOf(tool("1"), tool("2"))))
        assertEquals(ToolStatus.error, toolsStatus(listOf(tool("1"), failed)))
        val running = tool("3", status = ToolStatus.running)
        assertEquals(ToolStatus.running, toolsStatus(listOf(failed, running)))
    }

    @Test fun activityOnlyWhileWorking() {
        assertNull(activityLine(session(state = SessionState.idle), listOf(text("a"))))
        assertNull(activityLine(null, null))
    }

    @Test fun activityNamesTheRunningTool() {
        val working = session(state = SessionState.working)
        val running = tool("t", status = ToolStatus.running, summary = "cd D:/x")
        assertEquals("Running Bash: cd D:/x", activityLine(working, listOf(running)))
        assertEquals(
            "Running Bash",
            activityLine(working, listOf(tool("t", status = ToolStatus.running, summary = "")))
        )
    }

    @Test fun activityCountsSubAgentsThenThinks() {
        val working = session(state = SessionState.working)
        assertEquals("Thinking…", activityLine(working, listOf(tool("t"))))
        assertEquals(
            "2 sub-agents working",
            activityLine(working.copy(subagentsRunning = 2), listOf(text("a")))
        )
        assertEquals("1 sub-agent working", activityLine(working.copy(subagentsRunning = 1), null))
    }

    @Test fun activityWaitsForBackgroundAgentsOnceClaudeHasAnswered() {
        fun task(id: String, kind: BackgroundKind) = BackgroundTask(id, kind, "x", "t")
        val agent = task("a1", BackgroundKind.agent)
        val shell = task("b1", BackgroundKind.shell)
        val working = session(state = SessionState.working).copy(background = listOf(agent, shell))
        assertEquals("Waiting for 1 background agent", activityLine(working, listOf(text("a"))))
        val two = working.copy(background = listOf(agent, task("a2", BackgroundKind.agent)))
        assertEquals("Waiting for 2 background agents", activityLine(two, listOf(text("a"))))
        // Still at work: a tool just ran, or only shells run in the background.
        assertEquals("Thinking…", activityLine(working, listOf(tool("t"))))
        val shells = working.copy(background = listOf(shell))
        assertEquals("Thinking…", activityLine(shells, listOf(text("a"))))
    }
}
