package io.github.amaankhan63.afk.data.sessions

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Chat box's unsent text per session, kept while the app runs, so leaving a session and
 * opening it again finds the text where it was.
 */
@Singleton
class ComposerDrafts @Inject constructor() {
    private val drafts = ConcurrentHashMap<String, String>()

    operator fun get(sessionId: String): String = drafts[sessionId].orEmpty()

    operator fun set(sessionId: String, text: String) {
        if (text.isEmpty()) drafts.remove(sessionId) else drafts[sessionId] = text
    }
}
