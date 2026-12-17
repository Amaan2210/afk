package io.github.amaankhan63.afk.data.settings

/**
 * Which session notifications the user wants, one switch per channel. While [enabled] is off none
 * shows, and the channel switches keep their values for when it is on again.
 */
data class NotificationPrefs(
    val enabled: Boolean = true,
    val needsInput: Boolean = true,
    val finished: Boolean = true,
    val subagents: Boolean = false
)
