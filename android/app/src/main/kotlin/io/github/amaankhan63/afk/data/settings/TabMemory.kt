package io.github.amaankhan63.afk.data.settings

import android.util.Log
import io.github.amaankhan63.afk.di.AppScope
import io.github.amaankhan63.afk.ui.session.SessionTab
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The tab each session was last left on, so it opens there again. */
interface TabMemory {
    fun tab(sessionId: String): SessionTab

    fun remember(sessionId: String, tab: SessionTab)
}

/** Remembers nothing: every session opens on its terminal. */
object NoTabMemory : TabMemory {
    override fun tab(sessionId: String) = SessionTab.Terminal

    override fun remember(sessionId: String, tab: SessionTab) = Unit
}

/** Kept in the app's settings as the ids of the sessions last left on Chat: a restart keeps it. */
@Singleton
class StoredTabMemory @Inject constructor(
    private val store: AppSettingsStore,
    @AppScope private val scope: CoroutineScope
) : TabMemory {
    override fun tab(sessionId: String): SessionTab {
        val onChat = sessionId in store.settings.value.chatTabSessions
        return if (onChat) SessionTab.Chat else SessionTab.Terminal
    }

    override fun remember(sessionId: String, tab: SessionTab) {
        if (tab(sessionId) == tab) return
        scope.launch {
            try {
                store.update {
                    val ids = it.chatTabSessions
                    val chat = tab == SessionTab.Chat
                    it.copy(chatTabSessions = if (chat) ids + sessionId else ids - sessionId)
                }
            } catch (e: IOException) {
                // The session opens on its terminal next time; nothing else is lost.
                Log.w("TabMemory", "tab not saved", e)
            }
        }
    }
}
