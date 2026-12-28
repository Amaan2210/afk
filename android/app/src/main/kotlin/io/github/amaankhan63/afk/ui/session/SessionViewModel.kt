package io.github.amaankhan63.afk.ui.session

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.amaankhan63.afk.data.connection.ConnectionState
import io.github.amaankhan63.afk.data.connection.ERROR_DISCONNECTED
import io.github.amaankhan63.afk.data.protocol.AfkError
import io.github.amaankhan63.afk.data.protocol.ChatKind
import io.github.amaankhan63.afk.data.protocol.Pending
import io.github.amaankhan63.afk.data.protocol.Session
import io.github.amaankhan63.afk.data.protocol.SessionKind
import io.github.amaankhan63.afk.data.protocol.SessionState
import io.github.amaankhan63.afk.data.protocol.SlashCommand
import io.github.amaankhan63.afk.data.sessions.ComposerDrafts
import io.github.amaankhan63.afk.data.sessions.SessionsRepository
import io.github.amaankhan63.afk.data.settings.NoTabMemory
import io.github.amaankhan63.afk.data.settings.TabMemory
import io.github.amaankhan63.afk.data.uploads.PickedFile
import io.github.amaankhan63.afk.data.uploads.PickedFiles
import io.github.amaankhan63.afk.di.StripChipsFlow
import io.github.amaankhan63.afk.service.ForegroundTracker
import io.github.amaankhan63.afk.ui.navigation.Routes
import io.github.amaankhan63.afk.ui.session.chat.ChatEvents
import io.github.amaankhan63.afk.ui.session.terminal.ClaudeInput
import io.github.amaankhan63.afk.ui.session.terminal.InputBox
import io.github.amaankhan63.afk.ui.session.terminal.TerminalBridge
import io.github.amaankhan63.afk.ui.session.terminal.TerminalKeys
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Session [sessionId] as its screen shows it: its terminal, strip and tabs, what the composer and
 * the key bar type into it, and its actions. Failures of the actions go to [errors].
 */
@HiltViewModel
class SessionViewModel internal constructor(
    private val repo: SessionsRepository,
    private val sessionId: String,
    stripChips: Flow<List<StripChip>> = flowOf(DEFAULT_STRIP_CHIPS),
    private val drafts: ComposerDrafts = ComposerDrafts(),
    files: PickedFiles = NoFiles,
    private val tabs: TabMemory = NoTabMemory
) : ViewModel() {
    /** [savedStateHandle] holds the session's id as the route's `id`. */
    @Inject constructor(
        savedStateHandle: SavedStateHandle,
        repo: SessionsRepository,
        @StripChipsFlow stripChips: @JvmSuppressWildcards Flow<List<StripChip>>,
        drafts: ComposerDrafts,
        files: PickedFiles,
        tabs: TabMemory
    ) : this(
        repo,
        checkNotNull(savedStateHandle.get<String>(Routes.ARG_ID)) {
            "The session route has no ${Routes.ARG_ID}"
        },
        stripChips,
        drafts,
        files,
        tabs
    )

    /** The session's terminal. It lives as long as the view model, so a rotation keeps it. */
    val bridge = TerminalBridge(repo, sessionId, viewModelScope)

    /** The session's main thread, for the Chat tab. */
    val chat = ChatEvents(repo, sessionId, scope = viewModelScope)

    // Opens on the tab it was left on.
    private val tab = MutableStateFlow(tabs.tab(sessionId))

    // Starts from the draft left when the session was last open; every change is kept as the draft.
    private val composer = MutableStateFlow(drafts[sessionId])

    private val commandList = MutableStateFlow<List<SlashCommand>>(emptyList())

    // Asked once, on the first slash typed; a daemon too old to answer leaves the list empty.
    private var commandsAsked = false

    /** The slash commands the session's agent offers, for suggestions; empty until a slash. */
    val commands: StateFlow<List<SlashCommand>> = commandList

    /** The composer's text now, for the screen's field to start from. */
    val composerText: String get() = composer.value

    // The session as it changes, also for [sendLine]: it lives as long as the view model, not the
    // screen's subscription.
    private val current: StateFlow<Session?> = repo.session(sessionId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // The session, and since when it is working while it is.
    private val watched: Flow<Pair<Session?, Instant?>> =
        combine(current, repo.workingSince) { session, since -> session to since[sessionId] }

    // Buffered for the one screen that collects them, also across a rotation and while it shows
    // an earlier one.
    private val errorEvents = Channel<AfkError>(Channel.BUFFERED)
    private val resumedIds = Channel<String>(Channel.BUFFERED)
    private val closedEvents = Channel<Unit>(Channel.BUFFERED)
    private val composerTexts = Channel<String>(Channel.CONFLATED)

    /** Failures of [sendLine], [answer], [kill], [rename] and [resume], each shown once. */
    val errors: Flow<AfkError> = errorEvents.receiveAsFlow()

    /** The id of the session a [resume] started, for the screen to open. */
    val resumed: Flow<String> = resumedIds.receiveAsFlow()

    /** The session was killed or deleted, so the screen has nothing left to show. */
    val closed: Flow<Unit> = closedEvents.receiveAsFlow()

    /** The composer's new text after a change of tab carried text in or out, for the screen. */
    val composerSet: Flow<String> = composerTexts.receiveAsFlow()

    /** Files picked to send with the message; each one's laptop path goes into the composer. */
    val attachments = Attachments(
        repo,
        files,
        sessionId,
        viewModelScope,
        onUploaded = { setComposer(withPath(composer.value, it)) },
        onRemoved = { setComposer(withoutPath(composer.value, it)) }
    )

    private val carry = TabCarry(
        bridge = bridge,
        scope = viewModelScope,
        canType = ::canCarry,
        type = { repo.ptyInput(sessionId, it) },
        composer = { composer.value },
        setComposer = ::setComposer,
        box = ::inputBox
    )

    // A resume under way: a second tap meanwhile would start a second session.
    private var resuming = false

    /** The answers so far to several questions asked together; the card and composer share them. */
    val steps = QuestionSteps()

    val ui: StateFlow<SessionUiState> = combine(
        combine(watched, repo.strip(sessionId), repo.stats, ::Triple),
        stripChips,
        tab,
        combine(composer, steps.state, ::Pair),
        repo.connection
    ) { (watched, strip, stats), chips, selected, (text, stepsState), connection ->
        SessionUiState(
            watched.first,
            strip,
            stats,
            chips,
            selected,
            text,
            connection,
            workingSince = watched.second,
            steps = stepsState
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        SessionUiState(tab = tab.value, connection = repo.connection.value)
    )

    /**
     * Shows tab [t]. A change of tab carries unsent text between Claude's input box and the
     * composer (see [TabCarry]); the tabs and a settled swipe both call this, so the same tab
     * again does nothing.
     */
    fun selectTab(t: SessionTab) {
        if (tab.value == t) return
        tab.value = t
        tabs.remember(sessionId, t)
        if (t == SessionTab.Chat) carry.toChat() else carry.toTerminal()
    }

    fun onComposer(text: String) {
        composer.value = text
        if (text.startsWith("/")) askCommands()
    }

    /** Sets the composer's text from here, not from typing: the screen's field follows. */
    private fun setComposer(text: String) {
        composer.value = text
        composerTexts.trySend(text)
    }

    private fun askCommands() {
        if (commandsAsked || current.value?.kind == SessionKind.shell) return
        commandsAsked = true
        viewModelScope.launch {
            repo.listCommands(sessionId).onSuccess { commandList.value = it }
        }
    }

    init {
        viewModelScope.launch { composer.collect { drafts[sessionId] = it } }
    }

    /**
     * Sends the composer's text, empties the composer and returns true. While a question waits for
     * a typed answer the text answers it, on either tab: typed into the terminal it would be
     * dropped, and its Enter would pick option 1. While another prompt waits (a question without a
     * typed answer, or a permission) nothing is sent, as its Enter would confirm whatever the
     * prompt highlights: the text stays, [errors] says to answer the prompt, and this returns
     * false. Otherwise the text is typed, then Enter. While not connected the text would be
     * dropped, so it stays, [errors] says why, and this returns false.
     */
    fun sendLine(): Boolean {
        if (!connected()) return false
        val session = current.value
        val several = (session?.pending as? Pending.Question)?.takeIf { it.several }
        if (several != null) return answerStep(several)
        val question = session?.textQuestion()
        if (session?.pending != null && question == null) {
            errorEvents.trySend(AfkError(ERROR_PROMPT_WAITING, answerPromptHint(tab.value)))
            return false
        }
        val text = composer.value
        composer.value = ""
        if (question != null) {
            answer(question.id, null, text, null)
        } else {
            repo.typeLine(sessionId, text)
        }
        attachments.sent()
        return true
    }

    /**
     * Types [bytes] as they are, such as a key bar key's sequence. Esc on the Chat tab can stop a
     * message the agent has not answered yet, which then goes back into the composer. Claude puts
     * it back in its input box, and from there it moves into the composer, as on a change of tab;
     * Codex drops it, and its text comes from the Chat message Codex took back.
     */
    fun sendKeys(bytes: ByteArray) {
        repo.ptyInput(sessionId, bytes)
        val esc = bytes.contentEquals(TerminalKeys.ESC)
        if (esc && tab.value == SessionTab.Chat) takeBackStopped()
    }

    private var takingBack: Job? = null

    /**
     * Waits for the stopped message, in Claude's input box or, for Codex, among the messages it
     * took back, then puts it in the composer.
     *
     * Claude gives a message back only if Esc comes before its reply begins, even unseen. One it
     * keeps, with no reply text in Chat yet, comes from Chat once the turn has stopped and the
     * box is still empty.
     */
    private fun takeBackStopped() {
        takingBack?.cancel()
        val session = current.value
        if (session?.kind == SessionKind.codex) return takeBackFromChat()
        val unanswered = if (
            session?.kind == SessionKind.claude && session.state == SessionState.working
        ) {
            unansweredMessage()
        } else {
            null
        }
        takingBack = viewModelScope.launch {
            var waited = 0L
            while (waited < STOPPED_TEXT_WAIT_MS) {
                delay(CARRY_POLL_MS)
                waited += CARRY_POLL_MS
                if (tab.value != SessionTab.Chat) return@launch
                val box = bridge.agentInput(inputBox())
                if (box is ClaudeInput.Typed) {
                    carry.toChat()
                    return@launch
                }
                val stopped = current.value?.state != SessionState.working
                val kept = waited >= KEPT_MESSAGE_WAIT_MS && stopped && box == ClaudeInput.Empty
                if (unanswered != null && kept) {
                    setComposer(appended(composer.value, unanswered))
                    return@launch
                }
            }
        }
    }

    /**
     * The user's latest message in Chat, while no text of a reply to it shows; else null. Another
     * session's message is not the user's to take back.
     */
    private fun unansweredMessage(): String? {
        val events = chat.events.value.orEmpty().filter { !it.dropped }
        val last = events.indexOfLast { it.kind == ChatKind.user && it.from == null }
        if (last < 0) return null
        val replied = events.drop(last + 1).any {
            it.kind == ChatKind.assistant && !it.text.isNullOrBlank()
        }
        return if (replied) null else events[last].text?.takeIf { it.isNotBlank() }
    }

    /** Waits for Codex to take back the message it was stopped on, then puts its text back. */
    private fun takeBackFromChat() {
        val before = chat.events.value.orEmpty().filter { it.dropped }.map { it.id }.toSet()
        takingBack = viewModelScope.launch {
            var waited = 0L
            while (waited < STOPPED_TEXT_WAIT_MS) {
                delay(CARRY_POLL_MS)
                waited += CARRY_POLL_MS
                if (tab.value != SessionTab.Chat) return@launch
                val stopped = chat.events.value.orEmpty().lastOrNull {
                    it.kind == ChatKind.user && it.dropped && it.id !in before
                }
                val text = stopped?.text?.takeIf { it.isNotBlank() }
                if (text != null) {
                    setComposer(appended(composer.value, text))
                    return@launch
                }
            }
        }
    }

    /**
     * Answers prompt [pendingId] and returns true. While not connected nothing goes out: [errors]
     * says so and this returns false. A prompt that changed or is gone is reported, never answered
     * again: part may be typed.
     */
    fun answer(pendingId: String, choices: List<Int>?, text: String?, decision: String?): Boolean {
        if (!connected()) return false
        request(answering = true) {
            repo.answerPending(sessionId, pendingId, choices, text, decision)
        }
        return true
    }

    /**
     * The composer's text answers the question shown of several asked together, and the card moves
     * to the next. A question shown that takes no typed answer, or the check step, takes none:
     * [errors] says to answer the card.
     */
    private fun answerStep(question: Pending.Question): Boolean {
        val text = composer.value
        if (steps.shown(question)?.takesText != true || text.isBlank()) {
            errorEvents.trySend(AfkError(ERROR_PROMPT_WAITING, answerPromptHint(tab.value)))
            return false
        }
        composer.value = ""
        steps.answer(question, StepAnswer(text = text), advance = true)
        attachments.sent()
        return true
    }

    /**
     * Sends the answers to several questions asked together, once each has one, and returns whether
     * they went out. While not connected nothing goes out: [errors] says so.
     */
    fun submitSteps(question: Pending.Question): Boolean {
        val answers = steps.toSend(question) ?: return false
        if (!connected()) return false
        steps.sent(question)
        request(answering = true) { repo.answerPending(sessionId, question.id, answers = answers) }
        return true
    }

    /** Closes the agent's questions without answering them, as Esc does in its terminal. */
    fun cancelQuestions() {
        repo.ptyInput(sessionId, TerminalKeys.ESC)
    }

    /** Kills the session, or deletes it once ended; on success [closed] says so. */
    fun kill() {
        request(onSuccess = { closedEvents.trySend(Unit) }, call = { repo.killSession(sessionId) })
    }

    /** The new name shows once the daemon's update for the session arrives. */
    fun rename(name: String) {
        request(call = { repo.renameSession(sessionId, name) })
    }

    /** Resumes the ended session as a new one, whose id goes to [resumed]; once at a time. */
    fun resume() {
        if (resuming) return
        resuming = true
        request(onSuccess = { resumedIds.trySend(it) }, call = { repo.resumeSession(sessionId) })
            .invokeOnCompletion { resuming = false }
    }

    /** Shows the terminal at the grid its view last laid out, 80 × 24 before it has; also a retry. */
    fun attachTerminal() {
        bridge.attach(DEFAULT_COLS, DEFAULT_ROWS)
    }

    fun detachTerminal() {
        bridge.detach()
    }

    /** The screen is in front: the session's notifications are not shown. */
    fun onResumed() {
        ForegroundTracker.claim(this, sessionId)
    }

    /** Leaves in front a screen that came to the front meanwhile, such as a sub-agent's thread. */
    fun onPaused() {
        ForegroundTracker.release(this)
    }

    override fun onCleared() {
        bridge.detach()
        ForegroundTracker.release(this)
    }

    /** Typing into Claude's input box reaches it now, and no prompt would take the keys. */
    private fun canCarry(): Boolean {
        val session = current.value ?: return false
        return repo.connection.value is ConnectionState.Connected &&
            session.kind != SessionKind.shell &&
            session.state != SessionState.ended &&
            session.pending == null
    }

    /** How this session's agent draws its input box. */
    private fun inputBox(): InputBox =
        if (current.value?.kind == SessionKind.codex) InputBox.Codex else InputBox.Claude

    /** Whether the app is connected; when it is not, [errors] says so. */
    private fun connected(): Boolean {
        if (repo.connection.value is ConnectionState.Connected) return true
        errorEvents.trySend(AfkError(ERROR_DISCONNECTED, "Not connected"))
        return false
    }

    /**
     * Runs [call]; a success goes to [onSuccess], a failure to [errors]. [answering] says the call
     * answers a prompt.
     */
    private fun <T> request(
        onSuccess: (T) -> Unit = {},
        answering: Boolean = false,
        call: suspend () -> Result<T>
    ): Job = viewModelScope.launch {
        call()
            .onSuccess(onSuccess)
            .onFailure { errorEvents.trySend(it.asAfkError(answering)) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        /** How long Claude has to put a stopped message back in its input box. */
        const val STOPPED_TEXT_WAIT_MS = 3_000L

        /**
         * How long after Esc Chat's copy of a message Claude kept goes back: Claude gives one back
         * within about 300 ms.
         */
        const val KEPT_MESSAGE_WAIT_MS = 1_000L
        const val DEFAULT_COLS = 80
        const val DEFAULT_ROWS = 24

        /** Reads no file: for a view model made without the app's [PickedFiles]. */
        val NoFiles = object : PickedFiles {
            override fun describe(uri: String): PickedFile? = null

            override fun open(uri: String): java.io.InputStream? = null
        }

        /** A Send held back while a prompt the composer cannot answer waits. */
        const val ERROR_PROMPT_WAITING = "prompt_waiting"
    }
}
