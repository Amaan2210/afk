package io.github.amaankhan63.afk.ui.session

import io.github.amaankhan63.afk.data.protocol.SlashCommand
import org.junit.Assert.assertEquals
import org.junit.Test

class CommandSuggestionsTest {
    private val commands = listOf("clear", "commit-commands:commit", "compact", "model", "mode")
        .map { SlashCommand(it) }

    private fun names(text: String) = commandSuggestions(commands, text).map { it.name }

    @Test fun onlyForASlashAndAName() {
        assertEquals(emptyList<String>(), names(""))
        assertEquals(emptyList<String>(), names("hello /c"))
        assertEquals(emptyList<String>(), names("/clear now"))
    }

    @Test fun startingNamesComeBeforeHoldingOnes() {
        assertEquals(listOf("commit-commands:commit", "compact"), names("/com"))
        assertEquals(listOf("commit-commands:commit"), names("/commit"))
        assertEquals(listOf("model", "mode"), names("/MO"))
    }

    @Test fun aSlashAloneListsAll() = assertEquals(5, names("/").size)

    @Test fun aNameTypedOutInFullNeedsNoList() {
        assertEquals(emptyList<String>(), names("/clear"))
        assertEquals(listOf("model", "mode"), names("/mode"))
    }
}
