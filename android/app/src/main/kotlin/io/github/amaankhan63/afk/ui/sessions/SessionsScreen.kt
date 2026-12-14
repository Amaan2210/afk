package io.github.amaankhan63.afk.ui.sessions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.amaankhan63.afk.data.sessions.SessionFilter
import io.github.amaankhan63.afk.data.update.NewRelease
import io.github.amaankhan63.afk.ui.settings.AppSettingsViewModel
import java.time.Instant
import kotlinx.coroutines.delay

/** How often card ages and working durations are brought up to date. */
private const val CLOCK_TICK_MS = 30_000L

/** Room under the last card so the button does not cover it. */
private val FAB_CLEARANCE = 88.dp

/** The home screen: every session on the laptop, searchable and filterable. */
@Composable
fun SessionsScreen(onOpen: (String) -> Unit, onNew: () -> Unit, onSettings: () -> Unit) {
    val viewModel: SessionsViewModel = hiltViewModel()
    val appSettings: AppSettingsViewModel = hiltViewModel()
    val state by viewModel.ui.collectAsStateWithLifecycle()
    val release by viewModel.newRelease.collectAsStateWithLifecycle()
    val settings by appSettings.settings.collectAsStateWithLifecycle()
    // The field's text lives here, not in the round trip through the view model's flows: a
    // recomposition before that trip ends would put stale text back under the keyboard.
    var query by rememberSaveable { mutableStateOf(viewModel.ui.value.query) }
    // After process death the field gets its text back but the view model starts empty.
    LaunchedEffect(viewModel) { viewModel.onQuery(query) }
    val snackbar = remember { SnackbarHostState() }
    val open by rememberUpdatedState(onOpen)
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(CLOCK_TICK_MS)
            now = Instant.now()
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.errors.collect { snackbar.showSnackbar(it.message ?: it.code) }
    }
    LaunchedEffect(viewModel) { viewModel.resumed.collect { open(it) } }
    SessionsScreen(
        state = state.copy(query = query),
        onOpen = onOpen,
        onNew = onNew,
        onSettings = onSettings,
        onQuery = {
            query = it
            viewModel.onQuery(it)
        },
        onFilter = viewModel::onFilter,
        onRename = viewModel::rename,
        onKill = viewModel::kill,
        onResume = viewModel::resume,
        muted = settings.mutedSessions,
        onMute = appSettings::setMuted,
        onHide = appSettings::setHidden,
        allDone = settings.allDoneSessions,
        onAllDone = appSettings::setAllDone,
        groups = GroupActions(
            onNew = appSettings::newGroup,
            onRename = appSettings::renameGroup,
            onDelete = appSettings::deleteGroup,
            onMove = appSettings::moveGroup,
            onSet = appSettings::setGroup,
            onToggleFold = appSettings::toggleFold
        ),
        newRelease = release?.takeIf { it.version != settings.skippedUpdate },
        onSkipUpdate = appSettings::skipUpdate,
        disconnected = settings.disconnected,
        onConnect = { appSettings.setDisconnected(false) },
        snackbarHostState = snackbar,
        now = now
    )
}

/** What can be done to the owner's groups, as [AppSettingsViewModel] does it. */
class GroupActions(
    val onNew: (name: String, sessionId: String?) -> Unit = { _, _ -> },
    val onRename: (id: String, name: String) -> Unit = { _, _ -> },
    val onDelete: (id: String) -> Unit = {},
    val onMove: (id: String, by: Int) -> Unit = { _, _ -> },
    val onSet: (sessionId: String, groupId: String?) -> Unit = { _, _ -> },
    val onToggleFold: (id: String) -> Unit = {}
)

/**
 * The home screen as [state] describes it; a long press on a card opens its actions. With groups,
 * the cards sit under their groups' headings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
    state: SessionsUiState,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onSettings: () -> Unit,
    onQuery: (String) -> Unit,
    onFilter: (SessionFilter) -> Unit,
    onRename: (id: String, name: String) -> Unit = { _, _ -> },
    onKill: (id: String) -> Unit = {},
    onResume: (id: String) -> Unit = {},
    muted: Set<String> = emptySet(),
    onMute: (id: String, muted: Boolean) -> Unit = { _, _ -> },
    onHide: (id: String, hidden: Boolean) -> Unit = { _, _ -> },
    allDone: Set<String> = emptySet(),
    onAllDone: (id: String, on: Boolean) -> Unit = { _, _ -> },
    groups: GroupActions = GroupActions(),
    newRelease: NewRelease? = null,
    onSkipUpdate: (version: String) -> Unit = {},
    disconnected: Boolean = false,
    onConnect: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    now: Instant = Instant.now()
) {
    var actionsFor by rememberSaveable { mutableStateOf<String?>(null) }
    // The group being renamed; the empty id asks for a new group's name.
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sessions", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        floatingActionButton = {
            // The content overload: the icon-and-text one animates its text in and out.
            ExtendedFloatingActionButton(
                onClick = onNew,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text("New session", fontWeight = FontWeight.Bold)
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val top = Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 8.dp)
            if (disconnected) {
                DisconnectedBanner(onConnect, top)
            } else {
                LaptopStrip(
                    hostname = state.hostname,
                    stats = state.stats,
                    connection = state.connection,
                    modifier = top
                )
            }
            newRelease?.let {
                UpdateCard(
                    release = it,
                    onLater = { onSkipUpdate(it.version) },
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp)
                )
            }
            OutlinedTextField(
                value = state.query,
                onValueChange = onQuery,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                placeholder = { Text("Search sessions, projects, branches") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium
            )
            FilterBar(
                filter = state.filter,
                counts = state.counts,
                groups = state.grouping.groups,
                groupCounts = state.groupCounts,
                onFilter = onFilter,
                onNewGroup = { naming = "" },
                modifier = Modifier.padding(vertical = 8.dp)
            )
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("session-list"),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = FAB_CLEARANCE),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val order = state.grouping.groups
                state.sections.forEach { section ->
                    if (section.heading) {
                        item(key = section.key) {
                            val group = section.group
                            val at = order.indexOfFirst { it.id == group?.id }
                            GroupHeading(
                                section = section,
                                onToggleFold = { group?.let { groups.onToggleFold(it.id) } },
                                onRename = { naming = group?.id },
                                onMove = { by -> group?.let { groups.onMove(it.id, by) } },
                                onDelete = { group?.let { groups.onDelete(it.id) } },
                                canMoveUp = at > 0,
                                canMoveDown = at in 0 until order.lastIndex
                            )
                        }
                    }
                    if (!section.folded) {
                        items(section.sessions, key = { it.id }) { session ->
                            SessionCard(
                                session = session,
                                onClick = { onOpen(session.id) },
                                onLongClick = { actionsFor = session.id },
                                workingSince = state.workingSince[session.id],
                                now = now,
                                muted = session.id in muted,
                                lastSeen = disconnected,
                                allDone = session.id in allDone
                            )
                        }
                    }
                }
            }
        }
    }

    // Looked up in every session, not just the listed ones, on every change: the actions see the
    // session's current name and state, and stay open when a filter hides it.
    val target = state.allSessions.find { it.id == actionsFor }
    if (target != null) {
        SessionActionsSheet(
            session = target,
            onDismiss = { actionsFor = null },
            onRename = { onRename(target.id, it) },
            onKill = { onKill(target.id) },
            onResume = { onResume(target.id) },
            muted = target.id in muted,
            onMute = { onMute(target.id, it) },
            hidden = target.id in state.hidden,
            onHide = { onHide(target.id, it) },
            allDone = target.id in allDone,
            onAllDone = { onAllDone(target.id, it) },
            groups = state.grouping.groups,
            groupId = state.grouping.groupOf(target.id)?.id,
            onGroup = { groups.onSet(target.id, it) },
            onNewGroup = { groups.onNew(it, target.id) }
        )
    }
    naming?.let { id ->
        val current = state.grouping.groups.find { it.id == id }?.name.orEmpty()
        GroupNameDialog(
            current = current,
            onDismiss = { naming = null },
            onDone = { name ->
                if (id.isEmpty()) groups.onNew(name, null) else groups.onRename(id, name)
                naming = null
            }
        )
    }
    // A session the daemon removes takes its actions with it for good.
    LaunchedEffect(target == null) {
        if (target == null) actionsFor = null
    }
}
