package io.github.amaankhan63.afk.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.amaankhan63.afk.data.sessions.Grouping
import io.github.amaankhan63.afk.di.AppScope
import io.github.amaankhan63.afk.ui.session.DEFAULT_STRIP_CHIPS
import io.github.amaankhan63.afk.ui.session.StripChip
import io.github.amaankhan63.afk.ui.theme.AfkThemeId
import io.github.amaankhan63.afk.ui.theme.ThemeMode
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.enums.enumEntries
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.Json

/**
 * The app's settings, kept in the app's preferences next to the pairing under keys that start
 * with `settings.`. Enums are saved by name and the strip's chips as their names joined by commas,
 * in order. A value that is missing or not understood reads as its default, a font size out of
 * range as the nearest size allowed.
 *
 * One instance for the app: its [settings] read the file for as long as the app runs.
 */
@Singleton
class AppSettingsStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    @AppScope scope: CoroutineScope
) {
    /**
     * The defaults until the file is read. A read that fails keeps what was read last and is tried
     * again a second later, so the settings follow the file again once it can be read.
     */
    val settings: StateFlow<AppSettings> = dataStore.data
        .map(::decode)
        .retryWhen { cause, _ -> (cause is IOException).also { if (it) delay(READ_RETRY_MS) } }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    /**
     * Whether the owner disconnected the phone, from the file itself: unlike [settings], it never
     * says false before the file is read, so nothing connects for a moment at start. A file that
     * cannot be read says false, as a phone that was never disconnected.
     */
    val disconnected: Flow<Boolean> = dataStore.data
        .map { decode(it).disconnected }
        .catch { if (it is IOException) emit(false) else throw it }
        .distinctUntilChanged()

    /** Saves [transform] of the settings as saved, every field written; a failed write throws. */
    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs -> encode(transform(decode(prefs)), prefs) }
    }

    private companion object {
        val THEME = stringPreferencesKey("settings.theme")
        val MODE = stringPreferencesKey("settings.mode")
        val ALWAYS_DARK_TERMINAL = booleanPreferencesKey("settings.alwaysDarkTerminal")
        val STRIP_CHIPS = stringPreferencesKey("settings.stripChips")
        val STRIP_CHIPS_KNOWN = stringPreferencesKey("settings.stripChipsKnown")
        val NOTIF_ENABLED = booleanPreferencesKey("settings.notif.enabled")
        val NOTIF_NEEDS_INPUT = booleanPreferencesKey("settings.notif.needsInput")
        val NOTIF_FINISHED = booleanPreferencesKey("settings.notif.finished")
        val NOTIF_SUBAGENTS = booleanPreferencesKey("settings.notif.subagents")
        val TERMINAL_FONT_SP = intPreferencesKey("settings.terminalFontSp")
        val KEY_BAR = booleanPreferencesKey("settings.keyBar")
        val SWIPE_TABS = booleanPreferencesKey("settings.swipeTabs")
        val WORD_SUGGESTIONS = booleanPreferencesKey("settings.wordSuggestions")
        val MUTED_SESSIONS = stringSetPreferencesKey("settings.mutedSessions")
        val ALL_DONE_SESSIONS = stringSetPreferencesKey("settings.allDoneSessions")
        val HIDDEN_SESSIONS = stringSetPreferencesKey("settings.hiddenSessions")
        val DISCONNECTED = booleanPreferencesKey("settings.disconnected")
        val CHAT_TAB_SESSIONS = stringSetPreferencesKey("settings.chatTabSessions")
        val GROUPING = stringPreferencesKey("settings.grouping")
        val SKIPPED_UPDATE = stringPreferencesKey("settings.skippedUpdate")

        /** Lenient, so a grouping saved by a later version still reads. */
        val JSON = Json { ignoreUnknownKeys = true }

        const val SEPARATOR = ","
        const val READ_RETRY_MS = 1_000L

        fun decode(prefs: Preferences): AppSettings {
            val defaults = AppSettings()
            val notifications = defaults.notifications
            return AppSettings(
                theme = enumNamed(prefs[THEME], defaults.theme),
                mode = enumNamed(prefs[MODE], defaults.mode),
                alwaysDarkTerminal = prefs[ALWAYS_DARK_TERMINAL] ?: defaults.alwaysDarkTerminal,
                stripChips = stripChips(prefs),
                notifications = NotificationPrefs(
                    enabled = prefs[NOTIF_ENABLED] ?: notifications.enabled,
                    needsInput = prefs[NOTIF_NEEDS_INPUT] ?: notifications.needsInput,
                    finished = prefs[NOTIF_FINISHED] ?: notifications.finished,
                    subagents = prefs[NOTIF_SUBAGENTS] ?: notifications.subagents
                ),
                terminalFontSp = prefs[TERMINAL_FONT_SP]
                    ?.coerceIn(MIN_TERMINAL_FONT_SP, MAX_TERMINAL_FONT_SP)
                    ?: defaults.terminalFontSp,
                keyBar = prefs[KEY_BAR] ?: defaults.keyBar,
                swipeTabs = prefs[SWIPE_TABS] ?: defaults.swipeTabs,
                wordSuggestions = prefs[WORD_SUGGESTIONS] ?: defaults.wordSuggestions,
                mutedSessions = prefs[MUTED_SESSIONS] ?: defaults.mutedSessions,
                allDoneSessions = prefs[ALL_DONE_SESSIONS] ?: defaults.allDoneSessions,
                hiddenSessions = prefs[HIDDEN_SESSIONS] ?: defaults.hiddenSessions,
                chatTabSessions = prefs[CHAT_TAB_SESSIONS] ?: defaults.chatTabSessions,
                grouping = grouping(prefs[GROUPING]) ?: defaults.grouping,
                skippedUpdate = prefs[SKIPPED_UPDATE] ?: defaults.skippedUpdate,
                disconnected = prefs[DISCONNECTED] ?: defaults.disconnected
            )
        }

        fun encode(settings: AppSettings, prefs: MutablePreferences) {
            prefs[THEME] = settings.theme.name
            prefs[MODE] = settings.mode.name
            prefs[ALWAYS_DARK_TERMINAL] = settings.alwaysDarkTerminal
            prefs[STRIP_CHIPS] = settings.stripChips.joinToString(SEPARATOR) { it.name }
            prefs[STRIP_CHIPS_KNOWN] = StripChip.entries.joinToString(SEPARATOR) { it.name }
            prefs[NOTIF_ENABLED] = settings.notifications.enabled
            prefs[NOTIF_NEEDS_INPUT] = settings.notifications.needsInput
            prefs[NOTIF_FINISHED] = settings.notifications.finished
            prefs[NOTIF_SUBAGENTS] = settings.notifications.subagents
            prefs[TERMINAL_FONT_SP] = settings.terminalFontSp
            prefs[KEY_BAR] = settings.keyBar
            prefs[SWIPE_TABS] = settings.swipeTabs
            prefs[WORD_SUGGESTIONS] = settings.wordSuggestions
            prefs[MUTED_SESSIONS] = settings.mutedSessions
            prefs[ALL_DONE_SESSIONS] = settings.allDoneSessions
            prefs[HIDDEN_SESSIONS] = settings.hiddenSessions
            prefs[CHAT_TAB_SESSIONS] = settings.chatTabSessions
            prefs[GROUPING] = JSON.encodeToString(Grouping.serializer(), settings.grouping)
            prefs[SKIPPED_UPDATE] = settings.skippedUpdate
            prefs[DISCONNECTED] = settings.disconnected
        }

        /** The saved grouping; null when none was saved or it cannot be read. */
        fun grouping(saved: String?): Grouping? = saved?.let {
            try {
                JSON.decodeFromString(Grouping.serializer(), it)
            } catch (e: IllegalArgumentException) {
                // A SerializationException too: not JSON, or not a grouping.
                null
            }
        }

        /** Every chip but those added since the app began saving which chips it knew. */
        val CHIPS_KNOWN_BEFORE = StripChip.entries - StripChip.CtxTokens

        /**
         * The saved chips, plus any default chip added in an update since they were saved, so a
         * new default shows once; turning it off then sticks.
         */
        fun stripChips(prefs: Preferences): List<StripChip> {
            val saved = prefs[STRIP_CHIPS]?.let(::chips) ?: return DEFAULT_STRIP_CHIPS
            val known = prefs[STRIP_CHIPS_KNOWN]?.let(::chips) ?: CHIPS_KNOWN_BEFORE
            val added = DEFAULT_STRIP_CHIPS.filter { it !in known }
            if (added.all { it in saved }) return saved
            return StripChip.entries.filter { it in saved || it in added }
        }

        /** The chips [saved] names, in its order; an empty string is no chips at all. */
        fun chips(saved: String): List<StripChip> =
            saved.split(SEPARATOR).mapNotNull { enumNamed<StripChip>(it) }.distinct()

        inline fun <reified E : Enum<E>> enumNamed(name: String?): E? =
            enumEntries<E>().firstOrNull { it.name == name }

        inline fun <reified E : Enum<E>> enumNamed(name: String?, default: E): E =
            enumNamed<E>(name) ?: default
    }
}
