package io.github.amaankhan63.afk.ui.theme

import androidx.compose.ui.graphics.Color

data class AfkPalette(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val border: Color,
    val text: Color,
    val text2: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val amber: Color,
    val blue: Color,
    val green: Color,
    val claude: Color,
    val codex: Color,
    val shell: Color,
    /** Inline code in chat messages: teal, as in the app icon. */
    val code: Color,
    val accentGradient: List<Color>? = null
)
