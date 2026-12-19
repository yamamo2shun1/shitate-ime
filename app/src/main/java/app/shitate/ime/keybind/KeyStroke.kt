package app.shitate.ime.keybind

import android.view.KeyEvent

/**
 * キーと修飾キーの組み合わせ (「Ctrl+Space」など)。キーバインド設定の表の 1 項目の左側。
 *
 * 名前との変換 ([parse] / [toString]) は Android の実行時に頼らない (KeyEvent の定数だけを使う) ので、単体テストで確かめられる。
 */
data class KeyStroke(
    val keyCode: Int,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
    val meta: Boolean = false,
) {
    override fun toString(): String = buildString {
        if (ctrl) append("Ctrl+")
        if (alt) append("Alt+")
        if (shift) append("Shift+")
        if (meta) append("Meta+")
        append(NAMES_BY_CODE[keyCode] ?: "Keycode$keyCode")
    }

    companion object {
        /** キーの名前 (大文字小文字は区別しない) -> キーコード */
        private val CODES_BY_NAME: Map<String, Int> = buildMap {
            for (c in 'A'..'Z') put(c.toString(), KeyEvent.KEYCODE_A + (c - 'A'))
            for (d in '0'..'9') put(d.toString(), KeyEvent.KEYCODE_0 + (d - '0'))
            put("Space", KeyEvent.KEYCODE_SPACE)
            put("Enter", KeyEvent.KEYCODE_ENTER)
            put("NumpadEnter", KeyEvent.KEYCODE_NUMPAD_ENTER)
            put("Backspace", KeyEvent.KEYCODE_DEL)
            put("Delete", KeyEvent.KEYCODE_FORWARD_DEL)
            put("Escape", KeyEvent.KEYCODE_ESCAPE)
            put("Tab", KeyEvent.KEYCODE_TAB)
            put("Left", KeyEvent.KEYCODE_DPAD_LEFT)
            put("Right", KeyEvent.KEYCODE_DPAD_RIGHT)
            put("Up", KeyEvent.KEYCODE_DPAD_UP)
            put("Down", KeyEvent.KEYCODE_DPAD_DOWN)
            put("Home", KeyEvent.KEYCODE_MOVE_HOME)
            put("End", KeyEvent.KEYCODE_MOVE_END)
            put("PageUp", KeyEvent.KEYCODE_PAGE_UP)
            put("PageDown", KeyEvent.KEYCODE_PAGE_DOWN)
            put("Insert", KeyEvent.KEYCODE_INSERT)
            put("Grave", KeyEvent.KEYCODE_GRAVE)
            put("Minus", KeyEvent.KEYCODE_MINUS)
            put("Comma", KeyEvent.KEYCODE_COMMA)
            put("Period", KeyEvent.KEYCODE_PERIOD)
            put("Slash", KeyEvent.KEYCODE_SLASH)
            put("Semicolon", KeyEvent.KEYCODE_SEMICOLON)
            // 日本語キーボードのキー
            put("Henkan", KeyEvent.KEYCODE_HENKAN)
            put("Muhenkan", KeyEvent.KEYCODE_MUHENKAN)
            put("Eisu", KeyEvent.KEYCODE_EISU)
            put("Kana", KeyEvent.KEYCODE_KANA)
            put("KatakanaHiragana", KeyEvent.KEYCODE_KATAKANA_HIRAGANA)
            put("ZenkakuHankaku", KeyEvent.KEYCODE_ZENKAKU_HANKAKU)
            put("Yen", KeyEvent.KEYCODE_YEN)
            put("Ro", KeyEvent.KEYCODE_RO)
            put("LanguageSwitch", KeyEvent.KEYCODE_LANGUAGE_SWITCH)
            for (i in 1..12) put("F$i", KeyEvent.KEYCODE_F1 + (i - 1))
        }

        private val NAMES_BY_CODE: Map<Int, String> = CODES_BY_NAME.entries.associate { (k, v) -> v to k }

        private val LOWER_CODES: Map<String, Int> = CODES_BY_NAME.mapKeys { it.key.lowercase() }

        /** 「Ctrl+Shift+Space」のような書き方を読む。読めなければ null */
        fun parse(text: String): KeyStroke? {
            val parts = text.split('+').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) return null
            var ctrl = false
            var alt = false
            var shift = false
            var meta = false
            for (mod in parts.dropLast(1)) {
                when (mod.lowercase()) {
                    "ctrl", "control" -> ctrl = true
                    "alt" -> alt = true
                    "shift" -> shift = true
                    "meta", "win", "cmd", "super" -> meta = true
                    else -> return null
                }
            }
            val code = LOWER_CODES[parts.last().lowercase()] ?: return null
            return KeyStroke(code, ctrl, alt, shift, meta)
        }

        fun from(event: KeyEvent): KeyStroke =
            KeyStroke(event.keyCode, event.isCtrlPressed, event.isAltPressed, event.isShiftPressed, event.isMetaPressed)
    }
}
