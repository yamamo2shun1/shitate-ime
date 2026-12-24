package app.shitate.ime.keybind

import android.view.KeyEvent

/**
 * キーと修飾キーの組み合わせ (「Ctrl+Space」など)。キーバインド設定の表の 1 項目の左側。
 *
 * 名前で書いたキーは、キーの位置 ([keyCode]) で合わせる。
 * 記号で書いたキー (「Ctrl+\(」) は、配列にかかわらず、そのキーで打たれる文字 ([symbol]) で合わせる。
 * Shift は記号の中に含まれるので、記号のときの [shift] はいつも false、[keyCode] は KEYCODE_UNKNOWN。
 *
 * 名前との変換 ([parse] / [toString]) は Android の実行時に頼らない (KeyEvent の定数だけを使う) ので、単体テストで確かめられる。
 */
data class KeyStroke(
    val keyCode: Int,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
    val meta: Boolean = false,
    val symbol: Char? = null,
) {
    override fun toString(): String = buildString {
        if (ctrl) append("Ctrl+")
        if (alt) append("Alt+")
        if (shift) append("Shift+")
        if (meta) append("Meta+")
        if (symbol != null) append('\\').append(symbol) else append(NAMES_BY_CODE[keyCode] ?: "Keycode$keyCode")
    }

    /** [read] の結果。読めなければ [stroke] は null で、理由が分かれば [hint] に入る */
    data class Reading(val stroke: KeyStroke?, val hint: String? = null)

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

        /** 文字を引くときに残す修飾キー (Ctrl・Alt・Meta が付いたままだと、Android は文字を返さない) */
        private const val CHAR_META = KeyEvent.META_SHIFT_MASK or KeyEvent.META_NUM_LOCK_ON

        /** 「Ctrl+Shift+Space」「Ctrl+\(」のような書き方を読む。読めなければ null */
        fun parse(text: String): KeyStroke? = read(text).stroke

        /** [parse] と同じ。読めないときは、分かれば理由も返す */
        fun read(text: String): Reading {
            val parts = split(text)
            // 「+」や「Ctrl++」: 区切りの + だけで、キーが無い
            val barePlus = text.filterNot { it.isWhitespace() }.let { it == "+" || it.endsWith("++") }
            if (parts.isEmpty()) return Reading(null, if (barePlus) PLUS_HINT else null)
            var ctrl = false
            var alt = false
            var shift = false
            var meta = false
            for (mod in parts.dropLast(1)) {
                when (modifier(mod)) {
                    "ctrl" -> ctrl = true
                    "alt" -> alt = true
                    "shift" -> shift = true
                    "meta" -> meta = true
                    else -> return Reading(null)
                }
            }
            val key = parts.last()
            if (key.startsWith('\\')) {
                val symbol = key.drop(1)
                return when {
                    symbol.isEmpty() -> Reading(null, "\\ の後に記号がありません")
                    symbol.length != 1 || !isSymbol(symbol[0]) -> Reading(null, "\\ の後に書けるのは、半角の記号 1 つです")
                    shift -> Reading(null, "記号に Shift は付けません")
                    else -> Reading(KeyStroke(KeyEvent.KEYCODE_UNKNOWN, ctrl, alt, meta = meta, symbol = symbol[0]))
                }
            }
            val code = LOWER_CODES[key.lowercase()]
            return when {
                code != null -> Reading(KeyStroke(code, ctrl, alt, shift, meta))
                key.length == 1 && isSymbol(key[0]) -> Reading(null, "記号は \\$key と書きます")
                barePlus && modifier(key) != null -> Reading(null, PLUS_HINT)
                else -> Reading(null)
            }
        }

        private const val PLUS_HINT = "+ のキーは \\+ と書きます"

        /** + で分ける。\ のすぐ後の字は記号なので、区切りとみなさない */
        private fun split(text: String): List<String> {
            val parts = ArrayList<String>()
            val part = StringBuilder()
            var escaped = false
            for (c in text) {
                if (c == '+' && !escaped) {
                    parts.add(part.toString())
                    part.clear()
                } else {
                    part.append(c)
                }
                escaped = c == '\\' && !escaped
            }
            parts.add(part.toString())
            return parts.map { it.trim() }.filter { it.isNotEmpty() }
        }

        private fun modifier(name: String): String? = when (name.lowercase()) {
            "ctrl", "control" -> "ctrl"
            "alt" -> "alt"
            "shift" -> "shift"
            "meta", "win", "cmd", "super" -> "meta"
            else -> null
        }

        /** 半角 (ASCII) の記号か */
        private fun isSymbol(c: Char): Boolean = c in '!'..'~' && !c.isLetterOrDigit()

        /** 押したキーの位置 (名前で書いた行と合わせる) */
        fun from(event: KeyEvent): KeyStroke =
            KeyStroke(event.keyCode, event.isCtrlPressed, event.isAltPressed, event.isShiftPressed, event.isMetaPressed)

        /** 押したキーで打たれる記号 (記号で書いた行と合わせる)。記号を打つキーでなければ null */
        fun symbolFrom(event: KeyEvent): KeyStroke? =
            ofChar(event.getUnicodeChar(charMeta(event.metaState)), event.isCtrlPressed, event.isAltPressed, event.isMetaPressed)

        /** 文字を引くときの修飾キーの状態: Shift と Num Lock だけを残す (Caps Lock は見ない) */
        internal fun charMeta(metaState: Int): Int = metaState and CHAR_META

        /** [char] は [KeyEvent.getUnicodeChar] の値。文字が無い (0)・デッドキー (負)・英数字・空白なら null */
        internal fun ofChar(char: Int, ctrl: Boolean = false, alt: Boolean = false, meta: Boolean = false): KeyStroke? =
            if (char in 0x21..0x7e && isSymbol(char.toChar())) {
                KeyStroke(KeyEvent.KEYCODE_UNKNOWN, ctrl, alt, meta = meta, symbol = char.toChar())
            } else {
                null
            }
    }
}
