package com.khawar.studia.ui.theme

import androidx.compose.ui.graphics.Color

/** Shared muted subject palette and safe colour resolution for analytics and subject UI. */
object SubjectAppearance {
    val palette = listOf(
        "#91A99B", "#A6A0BC", "#C5AD91", "#8FA8B4", "#C39D9D",
        "#A4AE88", "#B39B9F", "#91A6A0", "#B5A98E", "#9A9EB1",
    )
    val symbols = listOf("●", "◆", "▲", "✦", "✿", "☾", "▣", "◉", "✚", "⬟")

    fun color(hex: String?, fallbackIndex: Int = 0): Color {
        val fallback = palette[(fallbackIndex and Int.MAX_VALUE) % palette.size]
        val value = hex?.takeIf { it.matches(Regex("^#[0-9A-Fa-f]{6}$")) } ?: fallback
        return runCatching { Color(android.graphics.Color.parseColor(value)) }
            .getOrElse { Color(android.graphics.Color.parseColor(fallback)) }
    }
}
