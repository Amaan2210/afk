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

    private val app = "D:\\Repos\\app"

    /** [two] having seen s1 and s2 in [app], both in AFK, and s3 in another folder in none. */
    private val seen = two.put("s1", "a").put("s2", "a")
        .placeNew(listOf("s1" to app, "s2" to app, "s3" to "C:\\work"))

    @Test fun theFirstListSeenPlacesNothing() {
        val first = two.put("s1", "a").placeNew(listOf("s1" to app, "s2" to app))
        assertNull(first.groupOf("s2"))
        assertEquals(setOf("s1", "s2"), first.known)
    }

    @Test fun aNewSessionJoinsTheGroupOfEverySessionInItsFolder() {
        val placed = seen.placeNew(
            listOf("s1" to app, "s2" to app, "s3" to "C:\\work", "s4" to "d:/repos/APP/")
        )
        assertEquals("AFK", placed.groupOf("s4")?.name)
        assertEquals(setOf("s1", "s2", "s3", "s4"), placed.known)
    }

    @Test fun aFolderSplitAcrossGroupsOrNonePlacesNothing() {
        val split = seen.put("s2", "b")
            .placeNew(listOf("s1" to app, "s2" to app, "s4" to app))
        assertNull(split.groupOf("s4"))
        val someInNone = seen.put("s2", null)
            .placeNew(listOf("s1" to app, "s2" to app, "s4" to app))
        assertNull(someInNone.groupOf("s4"))
        val alone = seen.placeNew(listOf("s1" to app, "s4" to "C:\\new"))
        assertNull(alone.groupOf("s4"))
    }

    @Test fun aKnownSessionTakenOutOfItsGroupStaysOut() {
        val out = seen.put("s3", null).placeNew(
            listOf("s1" to app, "s2" to app, "s3" to app)
        )
        assertNull(out.groupOf("s3"))
    }

    @Test fun hiddenSessionsDoNotCountAsTheFolders() {
        val withHidden = seen.put("s2", null).placeNew(
            listOf("s1" to app, "s2" to app, "s4" to app),
            hidden = setOf("s2")
        )
        assertEquals("AFK", withHidden.groupOf("s4")?.name)
    }
}
