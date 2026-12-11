package io.github.amaankhan63.afk.data.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupingTest {
    private val two = Grouping()
        .add("Bravent", id = "b").first
        .add("AFK", id = "a").first

    @Test fun aNewGroupGoesLast() = assertEquals(
        listOf("Bravent", "AFK"),
        two.groups.map { it.name }
    )

    @Test fun aSessionGoesInAGroupAndOut() {
        val put = two.put("s1", "a")
        assertEquals("AFK", put.groupOf("s1")?.name)
        assertNull(put.put("s1", null).groupOf("s1"))
    }

    @Test fun noSessionGoesInAGroupThatIsNot() = assertNull(two.put("s1", "gone").groupOf("s1"))

    @Test fun deletingAGroupLeavesItsSessionsInNone() {
        val gone = two.put("s1", "b").toggleFold("b").remove("b")
        assertNull(gone.groupOf("s1"))
        assertEquals(emptyMap<String, String>(), gone.members)
        assertEquals(emptySet<String>(), gone.folded)
    }

    @Test fun groupsMoveWithinTheList() {
        assertEquals(listOf("a", "b"), two.move("a", -1).groups.map { it.id })
        assertEquals(two, two.move("a", 1))
        assertEquals(two, two.move("b", -1))
    }

    @Test fun renamingTrims() = assertEquals("New", two.rename("a", " New ").groups[1].name)
}
