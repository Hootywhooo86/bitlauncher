package com.hootywhooo86.bitlauncher

/** What a screen reader calls a key. Letters say themselves; punctuation needs a word. */
object KeyNames {
    /** The strip above the keys, left to right (see KeyboardView.tool). */
    val TOOLS = listOf("Emoji", "GIFs", "Paste last copy", "Paste last copy", "Voice typing", "Editing keys", "Clipboard")

    private val MARKS = mapOf(
        "." to "Period", "," to "Comma", "?" to "Question mark", "!" to "Exclamation mark", "'" to "Apostrophe",
        "\"" to "Quote", ":" to "Colon", ";" to "Semicolon", "-" to "Hyphen", "_" to "Underscore", "/" to "Slash",
        "\\" to "Backslash", "|" to "Vertical bar", "@" to "At", "#" to "Hash", "&" to "Ampersand", "*" to "Asterisk",
        "(" to "Left bracket", ")" to "Right bracket", "[" to "Left square bracket", "]" to "Right square bracket",
        "{" to "Left curly bracket", "}" to "Right curly bracket", "<" to "Less than", ">" to "Greater than",
        "=" to "Equals", "+" to "Plus", "%" to "Percent", "^" to "Caret", "~" to "Tilde", "`" to "Backtick",
        "$" to "Dollar", "\u20AC" to "Euro", "\u00A3" to "Pound", "\u00B0" to "Degrees", "\u2022" to "Bullet",
    )

    fun of(text: String): String = MARKS[text] ?: if (text.length == 1 && text[0].isUpperCase()) "Capital $text" else text

    fun edit(id: String): String = when (id) {
        "left", "right", "up", "down" -> "Move $id"
        "select" -> "Select"
        "all" -> "Select all"
        "home" -> "Start of line"
        "end" -> "End of line"
        "top" -> "Start of text"
        "bottom" -> "End of text"
        else -> id.replaceFirstChar { it.uppercase() }
    }
}
