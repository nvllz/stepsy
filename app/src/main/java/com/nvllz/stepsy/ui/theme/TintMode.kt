package com.nvllz.stepsy.ui.theme

enum class TintMode(val key: String) {
    FILLED("filled"),
    OUTLINED("outlined"),
    MINIMAL("minimal");

    companion object {
        fun fromKey(key: String?): TintMode = entries.firstOrNull { it.key == key } ?: FILLED
    }
}
