package io.github.amaankhan63.afk.data.sessions

import java.util.UUID
import kotlinx.serialization.Serializable

/** A group the owner made for sessions, on the phone; [id] never changes, [name] can. */
@Serializable
data class SessionGroup(val id: String, val name: String)

/**
 * The owner's groups, in the order the list shows them; which group each session is in
 * ([members], session id to group id; a session in none is not there); the groups folded
 * shut in the list; and the sessions the phone has seen ([known]; null until it first saw a
 * list), so [placeNew] can tell a new one. Kept on the phone, like muted and hidden sessions.
 */
@Serializable
data class Grouping(
    val groups: List<SessionGroup> = emptyList(),
    val members: Map<String, String> = emptyMap(),
    val folded: Set<String> = emptySet(),
    val known: Set<String>? = null
) {
    /** The group session [sessionId] is in, or null. */
    fun groupOf(sessionId: String): SessionGroup? =
        members[sessionId]?.let { id -> groups.find { it.id == id } }

    /** With a new group [name] at the end, and the new group's id. */
    fun add(name: String, id: String = UUID.randomUUID().toString()): Pair<Grouping, String> =
        copy(groups = groups + SessionGroup(id, name.trim())) to id

    fun rename(id: String, name: String): Grouping =
        copy(groups = groups.map { if (it.id == id) it.copy(name = name.trim()) else it })

    /** Without group [id]; its sessions are in no group. */
    fun remove(id: String): Grouping = copy(
        groups = groups.filterNot { it.id == id },
        members = members.filterValues { it != id },
        folded = folded - id
    )

    /** Group [id] moved [by] places, up when negative, kept within the list. */
    fun move(id: String, by: Int): Grouping {
        val from = groups.indexOfFirst { it.id == id }
        if (from < 0) return this
        val to = (from + by).coerceIn(0, groups.lastIndex)
        if (to == from) return this
        val list = groups.toMutableList()
        list.add(to, list.removeAt(from))
        return copy(groups = list)
    }

    /** Session [sessionId] put in group [groupId], or in none when it is null or not a group. */
    fun put(sessionId: String, groupId: String?): Grouping = copy(
        members = if (groupId != null && groups.any { it.id == groupId }) {
            members + (sessionId to groupId)
        } else {
            members - sessionId
        }
    )

    fun toggleFold(id: String): Grouping =
        copy(folded = if (id in folded) folded - id else folded + id)

    /**
     * With each new session of [sessions] (id to folder) put in a group when every session already
     * known in its folder is in that one group, and [known] now [sessions]' ids. Sessions in
     * [hidden] are not counted as the folder's. The first list seen places nothing: every session
     * in it was there before.
     */
    fun placeNew(sessions: List<Pair<String, String>>, hidden: Set<String> = emptySet()): Grouping {
        val ids = sessions.map { it.first }.toSet()
        val seen = known ?: return copy(known = ids)
        var placed = members
        for ((id, folder) in sessions) {
            if (id in seen || id in placed) continue
            val inFolder = sessions.filter { (other, otherFolder) ->
                other in seen && other !in hidden && sameFolder(otherFolder, folder)
            }
            if (inFolder.isEmpty()) continue
            val group = inFolder.map { members[it.first] }.toSet().singleOrNull() ?: continue
            if (groups.any { it.id == group }) placed = placed + (id to group)
        }
        return copy(members = placed, known = ids)
    }
}

/** Whether two laptop paths name one folder: Windows paths, case and a last slash aside. */
internal fun sameFolder(a: String, b: String): Boolean = folderKey(a) == folderKey(b)

private fun folderKey(path: String): String =
    path.trim().replace('/', '\\').trimEnd('\\').lowercase()

/** The longest a group's name may be. */
const val GROUP_NAME_MAX = 40
