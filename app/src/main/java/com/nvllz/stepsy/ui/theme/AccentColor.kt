package com.nvllz.stepsy.ui.theme

import androidx.compose.ui.graphics.Color

enum class AccentColor(
    val key: String,
    val light: Color = Color.Unspecified,
    val dark: Color = Color.Unspecified,
    val isDynamic: Boolean = false,
) {
    DYNAMIC("dynamic", isDynamic = true),
    DEFAULT("default", Color(0xFF575757), Color(0xFF999999)),
    ROSE("rose", Color(0xFFA83A72), Color(0xFFE79BC0)),
    RED("red", Color(0xFFA63D36), Color(0xFFE99C92)),
    APRICOT("apricot", Color(0xFFA95414), Color(0xFFE8A773)),
    BROWN("brown", Color(0xFF7D5A42), Color(0xFFC9AD96)),
    AMBER("amber", Color(0xFF8A6A14), Color(0xFFDDC378)),
    OLIVE("olive", Color(0xFF66772E), Color(0xFFC4D18D)),
    GREEN("green", Color(0xFF337D4D), Color(0xFF8FD3A5)),
    TEAL("teal", Color(0xFF1E7879), Color(0xFF86CECD)),
    BLUE("blue", Color(0xFF3A61A6), Color(0xFF93B4E5)),
    VIOLET("violet", Color(0xFF7B3FA8), Color(0xFFC8A0E5));

    companion object {
        fun fromKey(key: String?): AccentColor = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
