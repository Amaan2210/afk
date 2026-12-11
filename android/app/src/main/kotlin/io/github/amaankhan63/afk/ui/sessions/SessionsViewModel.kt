package io.github.amaankhan63.afk.ui.sessions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.amaankhan63.afk.data.connection.ConnectionState
import io.github.amaankhan63.afk.data.pairing.PairingStore
import io.github.amaankhan63.afk.data.protocol.AfkError
import io.github.amaankhan63.afk.data.protocol.Session
import io.github.amaankhan63.afk.data.protocol.SessionState
import io.github.amaankhan63.afk.data.protocol.Stats
import io.github.amaankhan63.afk.data.sessions.Grouping
import io.github.amaankhan63.afk.data.sessions.NO_GROUP
import io.github.amaankhan63.afk.data.sessions.SessionFilter
import io.github.amaankhan63.afk.data.sessions.SessionGroup
import io.github.amaankhan63.afk.data.sessions.SessionOrder
import io.github.amaankhan63.afk.data.sessions.SessionSearch
import io.github.amaankhan63.afk.data.sessions.SessionsRepository
import io.github.amaankhan63.afk.data.sessions.StateFilter
import io.github.amaankhan63.afk.data.settings.AppSettingsStore
import io.github.amaankhan63.afk.data.update.NewRelease
import io.github.amaankhan63.afk.data.update.UpdateCheck
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * What the sessions screen shows. [sessions] is filtered, searched and ordered; [counts] counts
 * every session per state chip, whatever the filter and query; [hostname] is the name the owner
 * gave the laptop in Settings, else the laptop's own from the latest `hello`; [workingSince]
 * holds, per working session id, when it started working ([SessionsRepository.workingSince]);
 * [allSessions] is every session, unfiltered, as the repository lists them. Ended sessions are
 * never listed or counted: nothing can be done in one from the phone. [hidden] holds the ids of the
 * sessions hidden from the phone, which only the Hidden chip lists;
 * [pairingHost] is the host the app was paired with. [sections] are [sessions] under their
 * groups' headings ([grouping]); [groupCounts] counts the sessions not hidden per group id,
 * [NO_GROUP] for those in none.
 */
data class SessionsUiState(
    val sessions: List<Session> = emptyList(),
    val query: String = "",
    val filter: SessionFilter = SessionFilter(),
    val counts: Map<StateFilter, Int> = emptyMap(),
    val stats: Stats? = null,
    val hostname: String? = null,
    val connection: ConnectionState = ConnectionState.Disconnected,
    val workingSince: Map<String, Instant> = emptyMap(),
    val allSessions: List<Session> = emptyList(),
    val pairingHost: String? = null,
    val hidden: Set<String> = emptySet(),
    val grouping: Grouping = Grouping(),
    val sections: List<SessionSection> = emptyList(),
    val groupCounts: Map<String, Int> = emptyMap()
)

/**
 * Sessions under one heading: [group]'s, or "No group" when it is null. A [heading] of false
 * draws none: the owner has no groups, or the list shows one group. A [folded] section lists no
 * sessions; [needsYou] counts its sessions waiting on the owner.
 */
data class SessionSection(
    val group: SessionGroup?,
    val sessions: List<Session>,
    val heading: Boolean = true,
    val folded: Boolean = false,
    val needsYou: Int = 0
) {
    /** The section's key in the list. */
    val key: String get() = "group:" + (group?.id ?: NO_GROUP)
}

/** The sessions list as the screen filters and searches it, and the actions of its cards. */
@HiltViewModel
class SessionsViewModel internal constructor(
    private val repo: SessionsRepository,
    pairingHost: Flow<String?> = flowOf(null),
    hiddenIds: Flow<Set<String>> = flowOf(emptySet()),
    groupingFlow: Flow<Grouping> = flowOf(Grouping()),
    releases: Flow<NewRelease?> = flowOf(null)
) : ViewModel() {
    @Inject constructor(
        repo: SessionsRepository,
        pairingStore: PairingStore,
        settingsStore: AppSettingsStore,
        updateCheck: UpdateCheck
    ) : this(
        repo,
        // A pairing that cannot be read leaves the banner to say "the laptop".
        pairingStore.pairing.catch { emit(null) }.map { it?.host },
        settingsStore.settings.map { it.hiddenSessions },
        settingsStore.settings.map { it.grouping },
        updateCheck.newRelease
    )

    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(SessionFilter())

    // It lives as long as the view model, not the screen's subscription: a screen that comes
    // back while the connection is down still names the laptop.
    private val hostname: StateFlow<String?> = repo.connection
        .mapNotNull { it.hostname() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.connection.value.hostname())

    // Eager, so the list never waits on the first read of the pairing.
    private val pairedHost: StateFlow<String?> =
        pairingHost.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val hidden: StateFlow<Set<String>> =
        hiddenIds.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** A release newer than the app, once the check at the start found one. */
    val newRelease: StateFlow<NewRelease?> =
        releases.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val grouping: StateFlow<Grouping> =
        groupingFlow.stateIn(viewModelScope, SharingStarted.Eagerly, Grouping())

    // Buffered for the one screen that collects them, also across a rotation and while it shows
    // an earlier one.
    private val errorEvents = Channel<AfkError>(Channel.BUFFERED)
    private val resumedIds = Channel<String>(Channel.BUFFERED)

    /** Failures of [kill], [rename] and [resume], each shown once. */
    val errors: Flow<AfkError> = errorEvents.receiveAsFlow()

    /** The id of each session a [resume] started, for the screen to open. */
    val resumed: Flow<String> = resumedIds.receiveAsFlow()

    // A resume under way: a second tap meanwhile would start a second session.
    private var resuming = false

    val ui: StateFlow<SessionsUiState> = combine(
        combine(repo.sessions, repo.workingSince, ::Pair),
        combine(query, filter, hidden, grouping, ::Choices),
        repo.stats,
        repo.connection,
        combine(hostname, repo.daemonSettings, pairedHost) { host, settings, paired ->
            (settings?.laptopName ?: host) to paired
        }
    ) { (all, since), (q, f, hid, groups), stats, connection, (host, paired) ->
        uiState(all, since, q, f, stats, connection, host, paired, hid, groups)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        // What the repository holds now: a screen opening while connected draws the list at once,
        // not an empty, disconnected one for a frame.
        uiState(
            all = repo.sessions.value,
            since = repo.workingSince.value,
            q = query.value,
            f = filter.value,
            stats = repo.stats.value,
            connection = repo.connection.value,
            host = repo.daemonSettings.value?.laptopName ?: repo.connection.value.hostname(),
            paired = pairedHost.value,
            hid = hidden.value,
            groups = grouping.value
        )
    )

    fun onQuery(q: String) {
        query.value = q
    }

    fun onFilter(f: SessionFilter) {
        filter.value = f
    }

    fun kill(id: String) {
        request { repo.killSession(id) }
    }

    /** The new name shows once the daemon's update for the session arrives. */
    fun rename(id: String, name: String) {
        request { repo.renameSession(id, name) }
    }

    /** Resumes ended session [id] as a new one, whose id goes to [resumed]; once at a time. */
    fun resume(id: String) {
        if (resuming) return
        resuming = true
        request(onSuccess = { resumedIds.trySend(it) }) { repo.resumeSession(id) }
            .invokeOnCompletion { resuming = false }
    }

    /** Runs [call]; a success goes to [onSuccess], a failure to [errors]. */
    private fun <T> request(onSuccess: (T) -> Unit = {}, call: suspend () -> Result<T>): Job =
        viewModelScope.launch {
            call()
                .onSuccess(onSuccess)
                .onFailure { errorEvents.trySend(it.asAfkError()) }
        }

    /** What the owner chose: the query, the filter, the hidden sessions and the groups. */
    private data class Choices(
        val query: String,
        val filter: SessionFilter,
        val hidden: Set<String>,
        val grouping: Grouping
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        /**
         * The screen's state from each source it combines; [q] is the query, [f] the filter, [hid]
         * the hidden sessions' ids.
         */
        fun uiState(
            all: List<Session>,
            since: Map<String, Instant>,
            q: String,
            f: SessionFilter,
            stats: Stats?,
            connection: ConnectionState,
            host: String?,
            paired: String?,
            hid: Set<String> = emptySet(),
            groups: Grouping = Grouping()
        ): SessionsUiState {
            val live = all.filter { it.state != SessionState.ended }
            val (hiddenOnes, shown) = live.partition { it.id in hid }
            fun among(state: StateFilter) = if (state == StateFilter.Hidden) hiddenOnes else shown
            fun groupId(s: Session) = groups.groupOf(s.id)?.id ?: NO_GROUP
            // A group deleted while the list showed it: every group again.
            val group = f.group?.takeIf { g -> g == NO_GROUP || groups.groups.any { it.id == g } }
            val sessions = SessionOrder.sorted(
                among(f.state)
                    .filter(f::accepts)
                    .filter { group == null || groupId(it) == group }
                    .filter { SessionSearch.matches(it, q) }
            )
            return SessionsUiState(
                sessions = sessions,
                query = q,
                filter = f,
                counts = StateFilter.entries.associateWith { state ->
                    among(state).count(SessionFilter(state)::accepts)
                },
                stats = stats,
                hostname = host,
                connection = connection,
                workingSince = since,
                allSessions = all,
                pairingHost = paired,
                hidden = hid,
                grouping = groups,
                sections = sections(sessions, groups, headings = group == null),
                groupCounts = shown.groupingBy(::groupId).eachCount()
            )
        }

        /**
         * [sessions], in order, under their groups' headings in the groups' order, then those in
         * no group; a group with none of [sessions] is left out. One section without a heading
         * when there are no groups or no [headings].
         */
        fun sections(
            sessions: List<Session>,
            grouping: Grouping,
            headings: Boolean
        ): List<SessionSection> {
            if (!headings || grouping.groups.isEmpty()) {
                return listOf(SessionSection(null, sessions, heading = false))
            }
            val byGroup = sessions.groupBy { grouping.groupOf(it.id) }
            return (grouping.groups + listOf(null)).mapNotNull { g ->
                val inIt = byGroup[g] ?: return@mapNotNull null
                SessionSection(
                    group = g,
                    sessions = inIt,
                    folded = g != null && g.id in grouping.folded,
                    needsYou = inIt.count { it.state == SessionState.needs_input }
                )
            }
        }

        /** The laptop's name, from this connection's `hello`, if it is connected. */
        fun ConnectionState.hostname(): String? =
            (this as? ConnectionState.Connected)?.hello?.daemon?.hostname

        /** Every repository failure is an [AfkError]; anything else is reported as `internal`. */
        fun Throwable.asAfkError(): AfkError =
            this as? AfkError ?: AfkError("internal", message ?: toString())
    }
}
