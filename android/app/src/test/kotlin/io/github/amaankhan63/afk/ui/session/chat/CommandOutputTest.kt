package io.github.amaankhan63.afk.ui.session.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommandOutputTest {
    @Test fun shortOutputShowsWholeWithNoHint() {
        assertNull(foldedHint(lines = 1, open = false))
        assertNull(foldedHint(lines = OUTPUT_FOLDED_LINES, open = false))
    }

    @Test fun longOutputSaysHowMuchIsFolded() = assertEquals(
        "… 6 of 40 lines shown · tap for all",
        foldedHint(lines = 40, open = false)
    )

    @Test fun openedOutputSaysHowToFoldIt() =
        assertEquals("Tap to fold", foldedHint(lines = 40, open = true))
}
