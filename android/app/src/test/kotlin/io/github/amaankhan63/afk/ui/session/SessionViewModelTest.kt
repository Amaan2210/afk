package io.github.amaankhan63.afk.ui.session

import androidx.lifecycle.ViewModelStore
import io.github.amaankhan63.afk.data.connection.ConnectionState
import io.github.amaankhan63.afk.data.connection.ERROR_DISCONNECTED
import io.github.amaankhan63.afk.data.protocol.AfkError
import io.github.amaankhan63.afk.data.protocol.ChatKind
import io.github.amaankhan63.afk.data.protocol.ClientMessage
import io.github.amaankhan63.afk.data.protocol.ModelInfo
import io.github.amaankhan63.afk.data.protocol.Pending
import io.github.amaankhan63.afk.data.protocol.SessionKind
import io.github.amaankhan63.afk.data.protocol.SessionState
import io.github.amaankhan63.afk.data.protocol.SlashCommand
import io.github.amaankhan63.afk.data.protocol.Strip
import io.github.amaankhan63.afk.data.sessions.ChatUpdate
import io.github.amaankhan63.afk.data.sessions.ComposerDrafts
import io.github.amaankhan63.afk.data.sessions.FakeSessionsRepository
import io.github.amaankhan63.afk.data.sessions.HELLO
import io.github.amaankhan63.afk.data.sessions.PtyFrame
import io.github.amaankhan63.afk.data.sessions.chatEvent
import io.github.amaankhan63.afk.data.sessions.session
import io.github.amaankhan63.afk.data.uploads.PickedFile
import io.github.amaankhan63.afk.data.uploads.PickedFiles
import io.github.amaankhan63.afk.service.ForegroundTracker
import io.github.amaankhan63.afk.ui.holding
import io.github.amaankhan63.afk.ui.session.terminal.ClaudeScreens
import io.github.amaankhan63.afk.ui.session.terminal.TerminalKeys
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Robolectric: the terminal bridge the view model owns makes a main-thread Handler. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain, resetMain, UnconfinedTestDispatcher
@RunWith(RobolectricTestRunner::class)
class SessionViewModelTest {
    private val repo = FakeSessionsRepository()
    private lateinit var vm: SessionViewModel

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        vm = SessionViewModel(repo, "s_1")
    }

    @After fun tearDown() {
        vm.onPaused()
        Dispatchers.resetMain()
    }

    private fun question(multiSelect: Boolean = false) = Pending.Question(
        id = "q_1",
        text = "Which pet?",
        multiSelect = multiSelect,
        allowsText = true,
        options = listOf(Pending.Option("Cats"), Pending.Option("Dogs"))
    )

    /** Session s_1 waiting on [pending]. */
    private fun waiting(pending: Pending) =
        session("s_1", state = SessionState.needs_input).copy(pending = pending)

    /** Collects [flow] into [into] until the test ends, as a screen does. */
    private fun <T> TestScope.collecting(flow: Flow<T>, into: MutableList<T> = mutableListOf()) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.toList(into) }
    }

    @Test fun sendLineAppendsCarriageReturnAndClears() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        collecting(vm.ui)
        vm.onComposer("hello")
        assertEquals("hello", vm.ui.value.composer)

        assertTrue(vm.sendLine())

        assertArrayEquals("hello\r".toByteArray(), repo.lastInput)
        assertEquals("", vm.ui.value.composer)
    }

    /** Leaving the session and opening it again finds the unsent text; a sent one is gone. */
    @Test fun theDraftOutlivesTheScreen() {
        repo.connection.value = ConnectionState.Connected(HELLO)
        val drafts = ComposerDrafts()
        val store = ViewModelStore()
        store.holding { SessionViewModel(repo, "s_1", drafts = drafts) }.onComposer("half typed")
        store.clear()

        val reopened = ViewModelStore()
        val again = reopened.holding { SessionViewModel(repo, "s_1", drafts = drafts) }
        assertEquals("half typed", again.composerText)
        assertEquals("", drafts["s_2"])

        assertTrue(again.sendLine())
        reopened.clear()
        assertEquals("", drafts["s_1"])
    }

    /** A file sent from the phone puts its laptop path after what is typed, for the field too. */
    @Test fun anUploadedFilesPathGoesIntoTheComposer() = runTest {
        val files = object : PickedFiles {
            override fun describe(uri: String) = PickedFile("shot.png", 3)

            override fun open(uri: String): InputStream = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        }
        val withFiles = SessionViewModel(repo, "s_1", files = files)
        withFiles.onComposer("see")

        withFiles.attachments.add(listOf("content://1"))

        // The upload reads the file on another thread: wait for the text it sets.
        assertEquals("see C:\\up\\shot.png ", withFiles.composerSet.first())
        assertEquals("see C:\\up\\shot.png ", withFiles.composerText)
    }

    /** The commands are asked once, on the first slash, and not for a shell. */
    @Test fun aSlashAsksForTheCommandsOnce() = runTest {
        repo.commandsResult = Result.success(listOf(SlashCommand("clear")))
        vm.onComposer("hi")
        assertEquals(0, repo.commandLists)
        vm.onComposer("/")
        vm.onComposer("/c")
        assertEquals(1, repo.commandLists)
        assertEquals(listOf(SlashCommand("clear")), vm.commands.value)
    }

    /** Nothing typed sends Enter alone, as the Enter key would. */
    @Test fun sendLineWithNothingTypedSendsEnter() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        collecting(vm.ui)

        assertTrue(vm.sendLine())

        assertArrayEquals("\r".toByteArray(), repo.lastInput)
    }

    /** Typed into the terminal, the text would be dropped and Enter would pick option 1. */
    @Test fun sendLineAnswersAQuestionThatTakesText() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        repo.sessions.value = listOf(waiting(question()))
        collecting(vm.ui)
        assertEquals("Your answer…", vm.ui.value.composerPlaceholder)
        vm.onComposer("Use ferrets")

        assertTrue(vm.sendLine())

        assertEquals(
            listOf(FakeSessionsRepository.Answer("s_1", "q_1", null, "Use ferrets", null)),
            repo.answers
        )
        assertEquals(emptyList<Pair<String, ByteArray>>(), repo.ptyInputs)
        assertEquals("", vm.ui.value.composer)
    }

    /** Questions asked together: Pets picks an option, Name takes typed text. */
    private fun several() = question().copy(
        allowsText = false,
        header = "Pets",
        more = listOf(Pending.QuestionItem("Name", "What name?", false, true, emptyList()))
    )

    /** The composer types the answer to the question shown, and the card moves on. */
    @Test fun sendLineAnswersTheQuestionShownOfSeveral() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        val q = several()
        repo.sessions.value = listOf(waiting(q))
        collecting(vm.ui)
        assertEquals("Answer the questions above", vm.ui.value.composerPlaceholder)
        vm.onComposer("Rex")
        assertFalse(vm.sendLine()) // Pets takes no typed answer

        vm.steps.answer(q, StepAnswer(choices = listOf(1)), advance = true)
        assertEquals("Your answer to \"Name\"…", vm.ui.value.composerPlaceholder)
        assertTrue(vm.sendLine())
        assertEquals("", vm.ui.value.composer)
        assertEquals(2, vm.steps.of(q).step)
        assertEquals(emptyList<FakeSessionsRepository.Answer>(), repo.answers)

        assertTrue(vm.submitSteps(q))
        val sent = listOf(
            ClientMessage.AnswerItem(choiceIndices = listOf(1)),
            ClientMessage.AnswerItem(text = "Rex")
        )
        assertEquals(
            listOf(FakeSessionsRepository.Answer("s_1", "q_1", null, null, null, sent)),
            repo.answers
        )
        assertTrue(vm.steps.of(q).sent)
    }

    @Test fun severalQuestionsAreNotSentUntilEachHasAnAnswer() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        val q = several()
        repo.sessions.value = listOf(waiting(q))
        vm.steps.answer(q, StepAnswer(choices = listOf(0)), advance = true)
        assertFalse(vm.submitSteps(q))
        assertEquals(emptyList<FakeSessionsRepository.Answer>(), repo.answers)
    }

    @Test fun cancelQuestionsPressesEsc() = runTest {
        vm.cancelQuestions()
        assertArrayEquals(byteArrayOf(0x1b), repo.lastInput)
    }

    @Test fun sendLineTypesWhenNothingIsPending() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        repo.sessions.value = listOf(session("s_1", state = SessionState.working))
        collecting(vm.ui)
        vm.onComposer("ls")

        assertTrue(vm.sendLine())

        assertEquals(listOf("ls\r"), repo.ptyInputs.map { String(it.second) })
        assertEquals("Type, then send as a line…", vm.ui.value.composerPlaceholder)
    }

    /**
     * The daemon refuses free text on a multi-select question, and typed into the terminal the
     * text's Enter would confirm whatever the prompt highlights; so would a permission's.
     */
    @Test fun sendLineHoldsTheTextWhileAPromptTakesNoText() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        repo.sessions.value = listOf(waiting(question(multiSelect = true)))
        val errors = mutableListOf<AfkError>()
        collecting(vm.ui)
        collecting(vm.errors, errors)
        assertEquals("Answer the prompt above", vm.ui.value.composerPlaceholder)
        vm.onComposer("x")

        assertFalse(vm.sendLine())
        vm.selectTab(SessionTab.Chat)
        repo.sessions.value = listOf(waiting(Pending.Permission("p_1", "Bash", "rm -rf build")))
        assertFalse(vm.sendLine())

        assertEquals(emptyList<Pair<String, ByteArray>>(), repo.ptyInputs)
        assertEquals(emptyList<FakeSessionsRepository.Answer>(), repo.answers)
        assertEquals("x", vm.ui.value.composer)
        assertEquals(
            listOf("Answer the prompt above", "Answer the card above"),
            errors.map { it.message }
        )
        assertEquals("Answer the card above", vm.ui.value.composerPlaceholder)
    }

    @Test fun sendLineWhileDisconnectedKeepsTheText() = runTest {
        repo.connection.value = ConnectionState.Connecting(attempt = 1)
        val errors = mutableListOf<AfkError>()
        collecting(vm.ui)
        collecting(vm.errors, errors)
        vm.onComposer("hello")

        assertFalse(vm.sendLine())

        assertEquals(emptyList<Pair<String, ByteArray>>(), repo.ptyInputs)
        assertEquals("hello", vm.ui.value.composer)
        assertEquals(ERROR_DISCONNECTED, errors.single().code)
    }

    /** The repository's time for this session, which the list reads too. */
    @Test fun workingSinceIsTheRepositorysForThisSession() = runTest {
        val start = Instant.parse("2026-11-02T10:00:00Z")
        collecting(vm.ui)
        repo.sessions.value = listOf(session(id = "s_1", state = SessionState.working))

        repo.workingSince.value = mapOf("s_1" to start, "s_2" to start.plusSeconds(60))
        assertEquals(start, vm.ui.value.workingSince)

        repo.workingSince.value = mapOf("s_2" to start.plusSeconds(60))
        assertNull(vm.ui.value.workingSince)
    }

    @Test fun sendKeysWritesBytesUnchanged() {
        vm.sendKeys(byteArrayOf(0x1b, 0x03))
        assertArrayEquals(byteArrayOf(0x1b, 0x03), repo.lastInput)
        assertEquals("s_1", repo.ptyInputs.single().first)
    }

    /** Claude puts a message stopped with Esc back in its input box: from there to Chat. */
    @Test fun escOnChatBringsTheStoppedMessageBackToTheComposer() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        repo.sessions.value = listOf(session(id = "s_1", kind = SessionKind.claude))
        vm.attachTerminal()
        vm.selectTab(SessionTab.Chat)

        vm.sendKeys(TerminalKeys.ESC)
        advanceTimeBy(300)
        repo.ptyFrames("s_1").tryEmit(PtyFrame.Data(ClaudeScreens.typed("fix the bug")))
        advanceTimeBy(1_000)
        assertArrayEquals(ByteArray(11) { 0x7f }, repo.lastInput)

        repo.ptyFrames("s_1").tryEmit(PtyFrame.Data(ClaudeScreens.empty()))
        advanceTimeBy(2_000)
        assertEquals("fix the bug", vm.composerText)
    }

    /**
     * Once its reply has begun, unseen, Claude keeps a message Esc stops: with no reply text in
     * Chat, Chat's copy goes back to the composer once the turn has stopped.
     */
    @Test fun escOnChatBringsBackAMessageClaudeKept() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        repo.sessions.value =
            listOf(session(id = "s_1", kind = SessionKind.claude, state = SessionState.working))
        collecting(vm.chat.events)
        runCurrent()
        repo.chatUpdates("s_1").tryEmit(
            ChatUpdate.Snapshot(
                listOf(
                    chatEvent("e1", "an old reply"),
                    chatEvent("e2", "write a story").copy(kind = ChatKind.user)
                )
            )
        )
        runCurrent()
        vm.attachTerminal()
        vm.selectTab(SessionTab.Chat)
        repo.ptyFrames("s_1").tryEmit(PtyFrame.Data(ClaudeScreens.empty()))

        vm.sendKeys(TerminalKeys.ESC)
        advanceTimeBy(500)
        repo.sessions.value =
            listOf(session(id = "s_1", kind = SessionKind.claude, state = SessionState.idle))
        advanceTimeBy(400)
        assertEquals("", vm.composerText)

        advanceTimeBy(300)
        assertEquals("write a story", vm.composerText)
        assertArrayEquals(TerminalKeys.ESC, repo.lastInput)
    }

    /** Once reply text shows, Esc only stops it. */
    @Test fun escOnChatAfterReplyTextLeavesTheComposer() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        repo.sessions.value =
            listOf(session(id = "s_1", kind = SessionKind.claude, state = SessionState.working))
        collecting(vm.chat.events)
        runCurrent()
        repo.chatUpdates("s_1").tryEmit(
            ChatUpdate.Snapshot(
                listOf(
                    chatEvent("e1", "write a story").copy(kind = ChatKind.user),
                    chatEvent("e2", "Once upon a time")
                )
            )
        )
        runCurrent()
        vm.attachTerminal()
        vm.selectTab(SessionTab.Chat)
        repo.ptyFrames("s_1").tryEmit(PtyFrame.Data(ClaudeScreens.empty()))

        vm.sendKeys(TerminalKeys.ESC)
        repo.sessions.value =
            listOf(session(id = "s_1", kind = SessionKind.claude, state = SessionState.idle))
        advanceTimeBy(5_000)
        assertEquals("", vm.composerText)
    }

    /** Esc stops work on another session's message, but that message is not the user's. */
    @Test fun escOnChatLeavesAnotherSessionsMessageOut() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        repo.sessions.value =
            listOf(session(id = "s_1", kind = SessionKind.claude, state = SessionState.working))
        collecting(vm.chat.events)
        runCurrent()
        repo.chatUpdates("s_1").tryEmit(
            ChatUpdate.Snapshot(
                listOf(
                    chatEvent("e1", "an old reply"),
                    chatEvent("e2", "build part 2").copy(kind = ChatKind.user, from = "Planner")
                )
            )
        )
        runCurrent()
        vm.attachTerminal()
        vm.selectTab(SessionTab.Chat)
        repo.ptyFrames("s_1").tryEmit(PtyFrame.Data(ClaudeScreens.empty()))

        vm.sendKeys(TerminalKeys.ESC)
        repo.sessions.value =
            listOf(session(id = "s_1", kind = SessionKind.claude, state = SessionState.idle))
        advanceTimeBy(5_000)
        assertEquals("", vm.composerText)
    }

    @Test fun escOnTheTerminalTabLeavesTheTextThere() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        repo.sessions.value = listOf(session(id = "s_1", kind = SessionKind.claude))
        vm.attachTerminal()

        vm.sendKeys(TerminalKeys.ESC)
        repo.ptyFrames("s_1").tryEmit(PtyFrame.Data(ClaudeScreens.typed("fix the bug")))
        advanceTimeBy(5_000)
        assertArrayEquals(TerminalKeys.ESC, repo.lastInput)
        assertEquals("", vm.composerText)
    }

    @Test fun stripHiddenForShellSession() = runTest {
        collecting(vm.ui)
        repo.sessions.value = listOf(session(id = "s_1", kind = SessionKind.shell))
        // Values the default chips would show, were the session not a shell.
        repo.strip("s_1").value =
            Strip(at = "t", model = ModelInfo("m", "Fable 5.1"), costUsd = 3.6)

        assertEquals(emptyList<String>(), vm.ui.value.shownChips)
    }

    @Test fun stripShowsTheChipsThatHaveValues() = runTest {
        collecting(vm.ui)
        repo.sessions.value = listOf(session(id = "s_1", kind = SessionKind.claude))
        repo.strip("s_1").value =
            Strip(at = "t", model = ModelInfo("m", "Fable 5.1"), costUsd = 3.6)

        assertEquals(listOf("✦ Fable 5.1", "$3.60"), vm.ui.value.shownChips)
    }

    @Test fun setsForegroundTrackerWhileActive() {
        vm.onResumed()
        assertEquals("s_1", ForegroundTracker.foregroundSessionId.value)

        vm.onPaused()
        assertNull(ForegroundTracker.foregroundSessionId.value)
    }

    @Test fun pausingLeavesAnotherScreenInFront() {
        val thread = Any()
        vm.onResumed()
        // A sub-agent's thread came to the front before this screen paused.
        ForegroundTracker.claim(thread, "s_1")

        vm.onPaused()

        assertEquals("s_1", ForegroundTracker.foregroundSessionId.value)
        ForegroundTracker.release(thread)
        assertNull(ForegroundTracker.foregroundSessionId.value)
    }

    /** Before the view has laid out, the terminal asks the laptop for 80 × 24. */
    @Test fun attachBeforeLayoutAsksForTheDefaultGrid() {
        repo.connection.value = ConnectionState.Connected(HELLO)

        vm.attachTerminal()

        assertEquals(listOf(Triple("s_1", 80, 24)), repo.ptySubscriptions)
        vm.detachTerminal()
    }

    /**
     * Leaving the screen for good ends the terminal's subscription (clearing cancels the scope it
     * runs in; [TerminalBridgeTest] covers detach itself) and its claim to the front.
     */
    @Test fun clearingEndsTheTerminalAndReleasesTheForeground() {
        repo.connection.value = ConnectionState.Connected(HELLO)
        val store = ViewModelStore()
        val held = store.holding { SessionViewModel(repo, "s_1") }
        held.attachTerminal()
        held.onResumed()
        assertEquals("s_1", ForegroundTracker.foregroundSessionId.value)

        store.clear()

        assertNull(ForegroundTracker.foregroundSessionId.value)
        // Nothing subscribes again on a reconnect, and a new grid goes nowhere.
        repo.connection.value = ConnectionState.Connecting(1)
        repo.connection.value = ConnectionState.Connected(HELLO)
        held.bridge.onSizeChanged(100, 30)
        assertEquals(listOf(Triple("s_1", 80, 24)), repo.ptySubscriptions)
        assertEquals(emptyList<Triple<String, Int, Int>>(), repo.ptyResizes)
    }

    @Test fun selectedTabIsShown() = runTest {
        collecting(vm.ui)
        vm.selectTab(SessionTab.Chat)
        assertEquals(SessionTab.Chat, vm.ui.value.tab)
    }

    @Test fun answerGoesToTheRepository() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        assertTrue(vm.answer("q_1", listOf(1), null, null))
        assertEquals(
            listOf(FakeSessionsRepository.Answer("s_1", "q_1", listOf(1), null, null)),
            repo.answers
        )
    }

    /** The card stays answerable: nothing went out. */
    @Test fun answerWhileDisconnectedSendsNothing() = runTest {
        val errors = mutableListOf<AfkError>()
        collecting(vm.errors, errors)

        assertFalse(vm.answer("q_1", listOf(1), null, null))

        assertEquals(emptyList<FakeSessionsRepository.Answer>(), repo.answers)
        assertEquals(listOf(ERROR_DISCONNECTED), errors.map { it.code })
    }

    @Test fun changedPromptIsReportedNotRetried() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        val errors = mutableListOf<AfkError>()
        collecting(vm.errors, errors)
        repo.answerResult = Result.failure(AfkError("pending_changed", "q_1 changed"))

        vm.answer("q_1", null, null, "allow")

        assertEquals(1, repo.answers.size)
        assertEquals("The prompt changed; check the terminal", errors.single().message)
    }

    /** A card tapped after its prompt went away: the daemon has no such pending any more. */
    @Test fun answerToAPromptThatIsGoneSaysItChanged() = runTest {
        repo.connection.value = ConnectionState.Connected(HELLO)
        val errors = mutableListOf<AfkError>()
        collecting(vm.errors, errors)
        repo.answerResult = Result.failure(AfkError("not_found", "no pending q_1 on s_1"))

        vm.answer("q_1", listOf(0), null, null)

        assertEquals("The prompt changed; check the terminal", errors.single().message)
    }

    @Test fun killRenameAndResumeTargetTheSession() = runTest {
        val opened = mutableListOf<String>()
        collecting(vm.resumed, opened)
        vm.kill()
        vm.rename("api")
        vm.resume()

        assertEquals(listOf("s_1"), repo.killed)
        assertEquals(listOf("s_1" to "api"), repo.renamed)
        assertEquals(listOf("s_1"), repo.resumed)
        assertEquals(listOf("s_resumed"), opened)
    }

    /** A second tap while the first resume waits for its reply would start a second session. */
    @Test fun aResumeUnderWayIgnoresAnother() = runTest {
        val opened = mutableListOf<String>()
        collecting(vm.resumed, opened)
        val reply = CompletableDeferred<Result<String>>()
        repo.resumeReply = reply

        vm.resume()
        vm.resume()
        assertEquals(listOf("s_1"), repo.resumed)

        reply.complete(Result.success("s_resumed"))
        assertEquals(listOf("s_resumed"), opened)

        // Over, whatever its outcome: another resume goes out.
        repo.resumeReply = null
        vm.resume()
        assertEquals(listOf("s_1", "s_1"), repo.resumed)
    }

    /**
     * The screen may be away (a rotation) or busy showing an earlier failure: what happens
     * meanwhile waits for it, none of it dropped.
     */
    @Test fun eventsWaitForTheScreen() = runTest {
        repo.killResult = Result.failure(AfkError("not_found", "no session s_1"))
        repo.renameResult = Result.failure(AfkError("bad_request", "name taken"))
        vm.kill()
        vm.rename("api")
        vm.resume()

        val errors = mutableListOf<AfkError>()
        val opened = mutableListOf<String>()
        collecting(vm.errors, errors)
        collecting(vm.resumed, opened)

        assertEquals(listOf("not_found", "bad_request"), errors.map { it.code })
        assertEquals(listOf("s_resumed"), opened)
    }

    @Test fun aKillThatSucceedsClosesTheScreenAndOneThatFailsDoesNot() = runTest {
        val closed = mutableListOf<Unit>()
        collecting(vm.closed, closed)
        repo.killResult = Result.failure(AfkError("not_found", "no session s_1"))
        vm.kill()
        assertEquals(emptyList<Unit>(), closed)

        repo.killResult = Result.success(Unit)
        vm.kill()
        assertEquals(listOf(Unit), closed)
    }

    @Test fun failedRequestIsReported() = runTest {
        val errors = mutableListOf<AfkError>()
        collecting(vm.errors, errors)
        repo.killResult = Result.failure(AfkError("not_found", "no session s_1"))

        vm.kill()

        assertEquals("not_found", errors.single().code)
    }
}
