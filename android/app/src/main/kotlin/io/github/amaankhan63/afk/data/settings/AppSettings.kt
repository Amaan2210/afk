package io.github.amaankhan63.afk.data.settings

import io.github.amaankhan63.afk.data.sessions.Grouping
import io.github.amaankhan63.afk.ui.session.DEFAULT_STRIP_CHIPS
import io.github.amaankhan63.afk.ui.session.StripChip
import io.github.amaankhan63.afk.ui.theme.AfkThemeId
import io.github.amaankhan63.afk.ui.theme.ThemeMode

/** The smallest terminal font size Settings and a pinch allow, in sp. */
const val MIN_TERMINAL_FONT_SP = 10

/** The largest terminal font size Settings and a pinch allow, in sp. */
const val MAX_TERMINAL_FONT_SP = 20

/**
 * The app's own settings, kept on the phone; the laptop's live in the daemon. [stripChips] are the
 * status strip's chips in the order it shows them. [swipeTabs] lets a sideways swipe change
 * between a session's Terminal and Chat. [wordSuggestions] lets the keyboard suggest and correct
 * words typed into an agent's terminal. [mutedSessions] holds the ids of the sessions whose
 * notifications are off; [hiddenSessions] those the owner hid from the phone's list, which keep
 * running on the laptop and send no notifications. [chatTabSessions] holds the ids of the
 * sessions last left on their Chat tab, which open there again. [grouping] is the owner's groups
 * of sessions. [allDoneSessions] holds the ids of the sessions that notify that they finished
 * only once nothing runs in the background, and never for a sub-agent. [skippedUpdate] is the newer version whose notice the owner put off.
 * [disconnected] says the owner disconnected the phone: it stays paired but does not
 * connect, and nothing on the laptop stops.
 */
data class AppSettings(
    val theme: AfkThemeId = AfkThemeId.Graphite,
    val mode: ThemeMode = ThemeMode.System,
    val alwaysDarkTerminal: Boolean = false,
    val stripChips: List<StripChip> = DEFAULT_STRIP_CHIPS,
    val notifications: NotificationPrefs = NotificationPrefs(),
    val terminalFontSp: Int = 12,
    val keyBar: Boolean = true,
    val swipeTabs: Boolean = false,
    val wordSuggestions: Boolean = true,
    val mutedSessions: Set<String> = emptySet(),
    val allDoneSessions: Set<String> = emptySet(),
    val hiddenSessions: Set<String> = emptySet(),
    val chatTabSessions: Set<String> = emptySet(),
    val grouping: Grouping = Grouping(),
    val skippedUpdate: String = "",
    val disconnected: Boolean = false
)
