package io.github.amaankhan63.afk.ui.session.chat

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.data.protocol.AfkError
import io.github.amaankhan63.afk.data.protocol.ChatEvent
import io.github.amaankhan63.afk.data.protocol.ChatKind
import io.github.amaankhan63.afk.ui.theme.LocalAfkPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch

/**
 * The Chat tab: the thread's [events], oldest first; a spinner until the thread's first snapshot,
 * rather than "No messages yet" for a thread that may have many. A sub-agent's card opens its
 * thread through [onOpenThread]; a question's or permission's card answers through [onAnswer],
 * which says whether the answer went out; "Other…" focuses the composer through
 * [onFocusComposer], and is not offered without one (a sub-agent's thread). Several questions asked
 * together are answered step by step through [steps].
 *
 * Runs of tool calls fold into one row each (see [chatRows]). While the agent works, [activity]
 * says what it is doing on a line under the last row.
 *
 * The list keeps its end in view, through new events and a keyboard shrinking it, until the reader
 * scrolls away from the end; scrolling back to the end makes it follow again.
 *
 * A thread opens with its latest events. While it [hasOlder] ones, nearing the top calls
 * [onLoadOlder]; they go in above the rows in view, which stay where they are on screen.
 */
@Composable
fun ChatTab(
    events: List<ChatEvent>?,
    onOpenThread: (String) -> Unit,
    onAnswer: (pendingId: String, choices: List<Int>?, text: String?, decision: String?) -> Boolean,
    onFocusComposer: (() -> Unit)?,
    modifier: Modifier = Modifier,
    activity: String? = null,
    hasOlder: Boolean = false,
    loadingOlder: Boolean = false,
    onLoadOlder: () -> Unit = {},
    steps: StepsCard? = null
) {
    val rows = remember(events) { events?.filter(::hasRow)?.let(::chatRows) }
    val list = rememberLazyListState()
    // The last item: the activity line while there is one, else the last row.
    val lastIndex = (rows?.size ?: 0) - 1 + (if (activity != null) 1 else 0)
    // The keys of the tool cards and folded runs opened, and whether the list keeps its end in
    // view.
    var expanded by rememberSaveable { mutableStateOf(listOf<String>()) }
    var pinned by rememberSaveable { mutableStateOf(true) }

    // Only a reader's scroll moves the pin: one that starts with a drag, sampled once it (and its
    // fling) ends. The list's own jumps below never do.
    LaunchedEffect(list) {
        var dragged = false
        launch {
            list.interactionSource.interactions
                .filterIsInstance<DragInteraction.Start>()
                .collect { dragged = true }
        }
        snapshotFlow { list.isScrollInProgress }.collect { scrolling ->
            pinned = nextPinned(pinned, scrollEnded = dragged && !scrolling, list.canScrollForward)
            if (!scrolling) dragged = false
        }
    }
    // An append, or a keyboard shrinking the list, keeps a pinned list's end in view.
    LaunchedEffect(list, lastIndex) {
        snapshotFlow { list.layoutInfo.viewportSize.height }.collect {
            if (pinned && !rows.isNullOrEmpty()) list.jumpTo(lastIndex)
        }
    }

    // Near the top, the rows before come; again after each page, should the rows still be few.
    // A list kept at its end asks only when all its rows fit: not on opening, before its jump.
    val loadOlder by rememberUpdatedState(onLoadOlder)
    LaunchedEffect(list, hasOlder, rows?.size) {
        if (!hasOlder) return@LaunchedEffect
        snapshotFlow {
            val fits = !list.canScrollForward && !list.canScrollBackward
            list.firstVisibleItemIndex < LOAD_AHEAD_ROWS && (!pinned || fits)
        }.collect { near -> if (near) loadOlder() }
    }

    if (rows == null) {
        Loading(modifier)
    } else if (rows.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No messages yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        Box(modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = list,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(rows, key = { it.key }, contentType = ::contentType) { row ->
                    when (row) {
                        is ChatRow.Single -> ChatEventRow(
                            event = row.event,
                            toolExpanded = row.key in expanded,
                            onToggleTool = { expanded = expanded.toggled(row.key) },
                            onOpenThread = onOpenThread,
                            onAnswer = onAnswer,
                            onFocusComposer = onFocusComposer,
                            steps = steps
                        )

                        is ChatRow.Tools -> ToolGroupRow(
                            events = row.events,
                            expanded = row.key in expanded,
                            onToggle = { expanded = expanded.toggled(row.key) },
                            opened = expanded,
                            onToggleTool = { id -> expanded = expanded.toggled(id) }
                        )
                    }
                }
                if (activity != null) {
                    item(key = ACTIVITY_KEY, contentType = ACTIVITY_KEY) { ActivityLine(activity) }
                }
            }
            if (loadingOlder) LoadingOlder(Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
        }
    }
}

/** Rows this close to the top start fetching the ones before. */
private const val LOAD_AHEAD_ROWS = 10

/** Over the top of the list while older events are on their way. */
@Composable
private fun LoadingOlder(modifier: Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
            Text(
                "Loading older…",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

private const val ACTIVITY_KEY = "activity"
private const val TOOLS_CONTENT = "tools"

private fun contentType(row: ChatRow): Any = when (row) {
    is ChatRow.Single -> row.event.kind
    is ChatRow.Tools -> TOOLS_CONTENT
}

/** A thread whose history is on its way: a long one can take seconds to arrive. */
@Composable
private fun Loading(modifier: Modifier) {
    Column(
        modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
        Text(
            "Loading chat…",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

/** What the agent is doing now, quiet, with a small spinner. */
@Composable
private fun ActivityLine(text: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(12.dp),
            color = LocalAfkPalette.current.amber,
            strokeWidth = 1.5.dp
        )
        Text(
            text = text,
            color = colors.onSurfaceVariant,
            fontStyle = FontStyle.Italic,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Scrolls to the end of row [index]: a row taller than the list shows its last lines, not its
 * first. A reader's scroll in progress outranks it and makes it give up, and then decides the pin
 * itself when it ends; the caller keeps listening either way.
 */
private suspend fun LazyListState.jumpTo(index: Int) {
    try {
        // An offset past the row's end stops at the list's end.
        scrollToItem(index, scrollOffset = Int.MAX_VALUE)
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
    }
}

/** This list without [item] if it holds it, or with it if it does not. */
internal fun <T> List<T>.toggled(item: T): List<T> = if (item in this) this - item else this + item

/** Why the thread cannot be shown, as a line above the list. */
@Composable
fun ChatUnavailable(error: AfkError, modifier: Modifier = Modifier) {
    Text(
        text = "Chat unavailable: ${error.message ?: error.code}",
        modifier = modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall
    )
}

/**
 * Whether the list keeps its end in view after a scroll state change. A reader's scroll that
 * [scrollEnded] pins the list when it ended at the end (it cannot [canScrollForward]) and unpins
 * it when it ended above; nothing else moves the pin, so an append or a keyboard, which leave the
 * list able to scroll on, do not unpin it.
 */
internal fun nextPinned(
    wasPinned: Boolean,
    scrollEnded: Boolean,
    canScrollForward: Boolean
): Boolean = if (scrollEnded) !canScrollForward else wasPinned

/** Whether [event] takes a row: every event but a turn's end, which draws nothing. */
internal fun hasRow(event: ChatEvent): Boolean =
    event.kind != ChatKind.turn || event.turn?.phase == TURN_START
