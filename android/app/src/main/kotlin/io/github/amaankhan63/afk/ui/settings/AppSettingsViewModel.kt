package io.github.amaankhan63.afk.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.amaankhan63.afk.data.sessions.Grouping
import io.github.amaankhan63.afk.data.settings.AppSettings
import io.github.amaankhan63.afk.data.settings.AppSettingsStore
import io.github.amaankhan63.afk.data.settings.MAX_TERMINAL_FONT_SP
import io.github.amaankhan63.afk.data.settings.MIN_TERMINAL_FONT_SP
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The app's settings as the screens outside Settings read them, such as a session's terminal. */
@HiltViewModel
class AppSettingsViewModel @Inject constructor(private val store: AppSettingsStore) : ViewModel() {
    val settings: StateFlow<AppSettings> = store.settings

    /** Saves the terminal's font size, as a pinch changes it, within the sizes Settings allows. */
    fun setFontSize(sp: Int) {
        val size = sp.coerceIn(MIN_TERMINAL_FONT_SP, MAX_TERMINAL_FONT_SP)
        viewModelScope.launch {
            try {
                store.update { it.copy(terminalFontSp = size) }
            } catch (e: IOException) {
                // The size stays as it was; the next pinch tries again.
                Log.w(TAG, "font size not saved", e)
            }
        }
    }

    /** Turns session [sessionId]'s notifications off ([muted]) or back on, on this phone. */
    fun setMuted(sessionId: String, muted: Boolean) {
        viewModelScope.launch {
            try {
                store.update {
                    val ids = it.mutedSessions
                    it.copy(mutedSessions = if (muted) ids + sessionId else ids - sessionId)
                }
            } catch (e: IOException) {
                // It stays as it was; the next tap tries again.
                Log.w(TAG, "mute not saved", e)
            }
        }
    }

    /**
     * Makes session [sessionId] notify that it finished only once nothing runs in the background,
     * and never for a sub-agent ([on]), or as every session does.
     */
    fun setAllDone(sessionId: String, on: Boolean) {
        viewModelScope.launch {
            try {
                store.update {
                    val ids = it.allDoneSessions
                    it.copy(allDoneSessions = if (on) ids + sessionId else ids - sessionId)
                }
            } catch (e: IOException) {
                Log.w(TAG, "notify when all done not saved", e)
            }
        }
    }

    /**
     * Hides session [sessionId] from this phone's list ([hidden]), or shows it again. It keeps
     * running on the laptop; while hidden it sends no notifications.
     */
    fun setHidden(sessionId: String, hidden: Boolean) {
        viewModelScope.launch {
            try {
                store.update {
                    val ids = it.hiddenSessions
                    it.copy(hiddenSessions = if (hidden) ids + sessionId else ids - sessionId)
                }
            } catch (e: IOException) {
                // It stays as it was; the next tap tries again.
                Log.w(TAG, "hide not saved", e)
            }
        }
    }

    /** Connects the phone again after the owner disconnected it ([off] false), or disconnects it. */
    fun setDisconnected(off: Boolean) {
        viewModelScope.launch {
            try {
                store.update { it.copy(disconnected = off) }
            } catch (e: IOException) {
                // It stays as it was; the next tap tries again.
                Log.w(TAG, "connection choice not saved", e)
            }
        }
    }

    /** Makes group [name], at the end of the list, and puts session [sessionId] in it if given. */
    fun newGroup(name: String, sessionId: String? = null) = saveGrouping("group not made") {
        val (grouping, id) = it.add(name)
        if (sessionId == null) grouping else grouping.put(sessionId, id)
    }

    fun renameGroup(id: String, name: String) = saveGrouping("group not renamed") {
        it.rename(id, name)
    }

    /** Deletes group [id]; its sessions stay, in no group. */
    fun deleteGroup(id: String) = saveGrouping("group not deleted") { it.remove(id) }

    /** Moves group [id] [by] places in the list, up when negative. */
    fun moveGroup(id: String, by: Int) = saveGrouping("group not moved") { it.move(id, by) }

    /** Puts session [sessionId] in group [groupId], or in none when it is null. */
    fun setGroup(sessionId: String, groupId: String?) = saveGrouping("session not moved") {
        it.put(sessionId, groupId)
    }

    /** Folds group [id] shut in the list, or opens it. */
    fun toggleFold(id: String) = saveGrouping("fold not saved") { it.toggleFold(id) }

    /** Puts off the notice of version [version] until a later one is out. */
    fun skipUpdate(version: String) {
        viewModelScope.launch {
            try {
                store.update { it.copy(skippedUpdate = version) }
            } catch (e: IOException) {
                // The notice shows again at the next start.
                Log.w(TAG, "update notice not put off", e)
            }
        }
    }

    private fun saveGrouping(failure: String, change: (Grouping) -> Grouping) {
        viewModelScope.launch {
            try {
                store.update { it.copy(grouping = change(it.grouping)) }
            } catch (e: IOException) {
                // It stays as it was; the next tap tries again.
                Log.w(TAG, failure, e)
            }
        }
    }

    private companion object {
        const val TAG = "AppSettingsViewModel"
    }
}
