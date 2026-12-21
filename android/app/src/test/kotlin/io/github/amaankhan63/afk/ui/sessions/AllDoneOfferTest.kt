package io.github.amaankhan63.afk.ui.sessions

import io.github.amaankhan63.afk.data.protocol.SessionKind
import io.github.amaankhan63.afk.data.protocol.SessionState
import io.github.amaankhan63.afk.data.sessions.session
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AllDoneOfferTest {
    @Test fun claudeAndCodexOfferIt() {
        assertTrue(session(kind = SessionKind.claude).offersAllDone())
        assertTrue(session(kind = SessionKind.codex).offersAllDone())
    }

    /** A shell runs no background work AFK can see, and an ended session has none left. */
    @Test fun aShellOrAnEndedSessionDoesNot() {
        assertFalse(session(kind = SessionKind.shell).offersAllDone())
        assertFalse(session(kind = SessionKind.codex, state = SessionState.ended).offersAllDone())
    }
}
