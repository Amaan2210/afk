package io.github.amaankhan63.afk.ui.session.terminal

import io.github.amaankhan63.afk.data.connection.ConnectionState
import io.github.amaankhan63.afk.data.sessions.FakeSessionsRepository
import io.github.amaankhan63.afk.data.sessions.HELLO
import io.github.amaankhan63.afk.data.sessions.PtyFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Codex's input box read off the real emulator, from rows captured from Codex 0.179 at 60
 * columns: a rule, `› ` and the text, two spaces before each row after the first, a rule.
 */
@OptIn(ExperimentalCoroutinesApi::class) // runCurrent
@RunWith(RobolectricTestRunner::class)
class CodexInputBoxTest {
    private val repo = FakeSessionsRepository()
    private val rule = "─".repeat(COLS)

    private fun TestScope.read(bytes: ByteArray, box: InputBox = InputBox.Codex): ClaudeInput? {
        repo.connection.value = ConnectionState.Connected(HELLO)
        val bridge = TerminalBridge(repo, "s_1", backgroundScope)
        bridge.attach(COLS, ROWS)
        runCurrent()
        repo.ptyFrames("s_1").tryEmit(PtyFrame.Data(bytes))
        runCurrent()
        return bridge.agentInput(box)
    }

    /** The box holding [lines] as Codex shows them, the cursor after the last one. */
    private fun typed(vararg lines: String): ByteArray {
        val rows = listOf("• Codex's last answer", rule) +
            lines.mapIndexed { i, line -> (if (i == 0) "› " else "  ") + line } +
            listOf(rule, "  GPT-6.3-Astra low ·")
        return ClaudeScreens.screen(rows, 1 + lines.size, 2 + lines.last().length)
    }

    @Test fun theDimmedHintIsAnEmptyBox() = runTest {
        val rows = listOf(
            "• Codex's last answer",
            rule,
            "› \u001b[2mAsk Codex to do anything\u001b[22m",
            rule,
            "  ← for agents · ? for shortcuts"
        )
        assertEquals(ClaudeInput.Empty, read(ClaudeScreens.screen(rows, 2, 2)))
    }

    @Test fun wrappedRowsGetBackTheSpaceCodexDroppedAtTheWrap() = runTest {
        val read = read(
            typed(
                "hello there friend and a much longer line that should",
                "wrap across the right edge of this sixty column terminal"
            )
        )
        val text = "hello there friend and a much longer line that should wrap across the right " +
            "edge of this sixty column terminal"
        assertEquals(ClaudeInput.Typed(text, text.length), read)
    }

    @Test fun aLongWordCutAtTheEdgeIsJoinedWhole() = runTest {
        val read = read(
            typed("supercalifragilisticexpialidociousword_that_is_longer_tha", "n_the_row_itself")
        )
        val word = "supercalifragilisticexpialidociousword_that_is_longer_than_the_row_itself"
        assertEquals(ClaudeInput.Typed(word, word.length + 1), read)
    }

    @Test fun aPasteShownInShortIsNotRead() = runTest {
        assertNull(read(typed("[Pasted Content 1204 chars]")))
    }

    /** Read as Claude's, the box is not there: the mark differs. */
    @Test fun claudesReaderDoesNotSeeIt() = runTest {
        assertNull(read(typed("hello"), InputBox.Claude))
    }

    private companion object {
        const val COLS = 60
        const val ROWS = 12
    }
}
