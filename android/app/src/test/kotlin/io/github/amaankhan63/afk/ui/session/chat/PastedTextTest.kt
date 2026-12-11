package io.github.amaankhan63.afk.ui.session.chat

import io.github.amaankhan63.afk.ui.session.chat.MessagePart.Pasted
import io.github.amaankhan63.afk.ui.session.chat.MessagePart.Typed
import org.junit.Assert.assertEquals
import org.junit.Test

class PastedTextTest {
    @Test fun aPasteLosesItsTags() = assertEquals(
        listOf(Pasted("line one\nline two")),
        messageParts(
            "<pasted_content id=\"9b70\">\nline one\nline two\n</pasted_content id=\"9b70\">"
        )
    )

    @Test fun typedTextAroundAPasteStays() = assertEquals(
        listOf(Typed("Look at this:"), Pasted("log"), Typed("Why?")),
        messageParts("Look at this:\n<pasted_content id=\"a\">log</pasted_content id=\"a\">\nWhy?")
    )

    @Test fun twoPastesStayApart() = assertEquals(
        listOf(Pasted("a"), Pasted("b")),
        messageParts("<pasted_content>a</pasted_content>\n<pasted_content>b</pasted_content>")
    )

    @Test fun plainTextIsOnePiece() =
        assertEquals(listOf(Typed("hello")), messageParts("hello"))
}
