package app.shitate.ime.keybind

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KeyMapTest {
    private val keyMap = KeyMap.parse(File("src/main/assets/keymap_default.tsv").readText())

    @Test fun defaultFileHasNoErrors() {
        assertTrue("読めない行: ${keyMap.errors}", keyMap.errors.isEmpty())
        assertTrue(keyMap.size > 0)
    }

    @Test fun directInputPredictionKeys() {
        assertEquals(KeyAction.NEXT_CANDIDATE, keyMap.lookup(ImeState.DIRECT, KeyStroke(KeyEvent.KEYCODE_TAB)))
        assertEquals(KeyAction.PREV_CANDIDATE, keyMap.lookup(ImeState.DIRECT, KeyStroke(KeyEvent.KEYCODE_TAB, shift = true)))
        assertEquals(KeyAction.COMMIT, keyMap.lookup(ImeState.DIRECT, KeyStroke(KeyEvent.KEYCODE_ENTER)))
    }

    @Test fun parseKeyStroke() {
        assertEquals(KeyStroke(KeyEvent.KEYCODE_SPACE, ctrl = true), KeyStroke.parse("Ctrl+Space"))
        assertEquals(KeyStroke(KeyEvent.KEYCODE_SPACE, ctrl = true), KeyStroke.parse("control + space"))
        assertEquals(KeyStroke(KeyEvent.KEYCODE_H, ctrl = true, shift = true), KeyStroke.parse("Shift+Ctrl+H"))
        assertEquals(KeyStroke(KeyEvent.KEYCODE_HENKAN), KeyStroke.parse("Henkan"))
        assertEquals(KeyStroke(KeyEvent.KEYCODE_F5), KeyStroke.parse("F5"))
        assertNull(KeyStroke.parse("Hyper+A"))
        assertNull(KeyStroke.parse("NoSuchKey"))
        assertNull(KeyStroke.parse(""))
    }

    @Test fun keyStrokeRoundTrip() {
        for (text in listOf("Ctrl+Space", "Alt+Grave", "Ctrl+\\(", "Ctrl+Alt+Meta+\\+", "\\\\", "Ctrl+Shift+Left", "ZenkakuHankaku", "Enter", "A", "F12")) {
            assertEquals(text, KeyStroke.parse(text).toString())
        }
    }

    @Test fun lookupByState() {
        val space = KeyStroke(KeyEvent.KEYCODE_SPACE)
        assertEquals(KeyAction.CONVERT, keyMap.lookup(ImeState.COMPOSITION, space))
        // 入力前の Space はキーバインド設定に無い (アプリに空白として渡す)
        assertNull(keyMap.lookup(ImeState.PRECOMPOSITION, space))
        val toggle = KeyStroke(KeyEvent.KEYCODE_SPACE, ctrl = true)
        for (s in ImeState.entries) assertEquals(KeyAction.TOGGLE_MODE, keyMap.lookup(s, toggle))
        assertEquals(KeyAction.KANA_MODE, keyMap.lookup(ImeState.DIRECT, KeyStroke(KeyEvent.KEYCODE_HENKAN)))
        assertEquals(KeyAction.DIRECT_MODE, keyMap.lookup(ImeState.COMPOSITION, KeyStroke(KeyEvent.KEYCODE_MUHENKAN)))
        // 変換中: Space で次、Shift+Space で前、Enter で確定、Esc・Backspace で読みに戻る
        assertEquals(KeyAction.NEXT_CANDIDATE, keyMap.lookup(ImeState.CONVERSION, space))
        assertEquals(KeyAction.PREV_CANDIDATE, keyMap.lookup(ImeState.CONVERSION, KeyStroke(KeyEvent.KEYCODE_SPACE, shift = true)))
        assertEquals(KeyAction.COMMIT, keyMap.lookup(ImeState.CONVERSION, KeyStroke(KeyEvent.KEYCODE_ENTER)))
        assertEquals(KeyAction.CANCEL, keyMap.lookup(ImeState.CONVERSION, KeyStroke(KeyEvent.KEYCODE_ESCAPE)))
        assertEquals(KeyAction.CANCEL, keyMap.lookup(ImeState.CONVERSION, KeyStroke(KeyEvent.KEYCODE_DEL)))
    }

    @Test fun userMapOverridesAndReportsErrors() {
        val user = KeyMap.parse("composition\tSpace\tcommit\nComposition\tBadKey\tCommit\n")
        val merged = keyMap.overriddenBy(user)
        assertEquals(KeyAction.COMMIT, merged.lookup(ImeState.COMPOSITION, KeyStroke(KeyEvent.KEYCODE_SPACE)))
        assertEquals(1, merged.errors.size)
        // 上書きしていない項目はそのまま
        assertEquals(KeyAction.BACKSPACE, merged.lookup(ImeState.COMPOSITION, KeyStroke(KeyEvent.KEYCODE_DEL)))
    }

    @Test fun reconvertKeysOnlyBeforeInput() {
        val henkan = KeyStroke.parse("Henkan")!!
        val shiftSpace = KeyStroke.parse("Shift+Space")!!
        assertEquals(KeyAction.RECONVERT, keyMap.lookup(ImeState.PRECOMPOSITION, henkan))
        assertEquals(KeyAction.RECONVERT, keyMap.lookup(ImeState.PRECOMPOSITION, shiftSpace))
        assertEquals(KeyAction.PREV_CANDIDATE, keyMap.lookup(ImeState.CONVERSION, shiftSpace))
        assertNull(keyMap.lookup(ImeState.DIRECT, shiftSpace))
        // 確定の取り消しは既定のキーが無いが、名前で割り当てられる
        val user = KeyMap.parse("Precomposition\tCtrl+Backspace\tUndoCommit")
        assertTrue(user.errors.isEmpty())
        assertEquals(KeyAction.UNDO_COMMIT, user.lookup(ImeState.PRECOMPOSITION, KeyStroke.parse("Ctrl+Backspace")!!))
    }

    @Test fun launcherOpensOnlyBeforeInput() {
        val altX = KeyStroke.parse("Alt+X")!!
        for (s in listOf(ImeState.DIRECT, ImeState.PRECOMPOSITION)) assertEquals(KeyAction.SHOW_LAUNCHER, keyMap.lookup(s, altX))
        for (s in listOf(ImeState.COMPOSITION, ImeState.CONVERSION)) assertNull(keyMap.lookup(s, altX))
        // 別のキーに移し、Alt+X の割り当てを外す
        val user = keyMap.overriddenBy(KeyMap.parse("Direct\tCtrl+L\tShowLauncher\nDirect\tAlt+X\tUnbind"))
        assertTrue(user.errors.isEmpty())
        assertEquals(KeyAction.SHOW_LAUNCHER, user.lookup(ImeState.DIRECT, KeyStroke.parse("Ctrl+L")!!))
        assertNull(user.lookup(ImeState.DIRECT, altX))
        assertEquals(KeyAction.SHOW_LAUNCHER, user.lookup(ImeState.PRECOMPOSITION, altX))
    }

    @Test fun unbindNeverRevivesTheOtherStyle() {
        val position = KeyStroke.parse("Ctrl+Shift+9")!!
        val symbol = KeyStroke.parse("Ctrl+\\(")!!
        fun action(vararg lines: String) = composition(*lines).lookup(ImeState.COMPOSITION, position, symbol)
        assertNull(action("Ctrl+Shift+9\tCommit", "Ctrl+\\(\tUnbind"))
        assertNull(action("Ctrl+\\(\tCommit", "Ctrl+Shift+9\tUnbind"))
        // 外した後に書いた行は効く
        assertEquals(KeyAction.CANCEL, action("Ctrl+Shift+9\tUnbind", "Ctrl+\\(\tCancel"))
        assertEquals(KeyAction.CANCEL, action("Ctrl+Shift+9\tUnbind", "Ctrl+Shift+9\tCancel"))
    }

    @Test fun candidatePageKeysWhileConverting() {
        assertEquals(KeyAction.NEXT_CANDIDATE_PAGE, keyMap.lookup(ImeState.CONVERSION, KeyStroke.parse("PageDown")!!))
        assertEquals(KeyAction.PREV_CANDIDATE_PAGE, keyMap.lookup(ImeState.CONVERSION, KeyStroke.parse("PageUp")!!))
        assertNull(keyMap.lookup(ImeState.PRECOMPOSITION, KeyStroke.parse("PageDown")!!))
        val user = KeyMap.parse("Conversion\tCtrl+N\tNextCandidatePage")
        assertTrue(user.errors.isEmpty())
        assertEquals(KeyAction.NEXT_CANDIDATE_PAGE, user.lookup(ImeState.CONVERSION, KeyStroke.parse("Ctrl+N")!!))
    }

    // ---- 記号で書いた行 (打たれる文字で合わせる) ----

    /** US 配列の Ctrl+Shift+9 (「(」が打たれる) */
    private val ctrlShift9 = KeyStroke(KeyEvent.KEYCODE_9, ctrl = true, shift = true)
    private val ctrlParen = KeyStroke.ofChar('('.code, ctrl = true)

    private fun composition(vararg lines: String) = KeyMap.parse(lines.joinToString("\n") { "Composition\t$it" })

    @Test fun parseEverySymbol() {
        val symbols = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
        assertEquals(32, symbols.length)
        for (c in symbols) {
            val stroke = KeyStroke.parse("Ctrl+\\$c")
            assertEquals(KeyStroke.ofChar(c.code, ctrl = true), stroke)
            assertEquals("Ctrl+\\$c", stroke.toString())
            assertEquals(c, KeyStroke.parse("\\$c")!!.symbol)
        }
        assertEquals(KeyStroke.ofChar('+'.code, ctrl = true, alt = true), KeyStroke.parse(" alt + Control + \\+ "))
        assertEquals(KeyStroke.ofChar('('.code, meta = true), KeyStroke.parse("Win+\\("))
    }

    @Test fun namesStillReadAsPositions() {
        assertEquals(KeyStroke(KeyEvent.KEYCODE_GRAVE, alt = true), KeyStroke.parse("Alt+Grave"))
        assertEquals(KeyStroke(KeyEvent.KEYCODE_MINUS), KeyStroke.parse("minus"))
        assertEquals(KeyStroke(KeyEvent.KEYCODE_9, ctrl = true, shift = true), KeyStroke.parse("Ctrl+Shift+9"))
        assertEquals(KeyStroke(KeyEvent.KEYCODE_YEN), KeyStroke.parse("Yen"))
        // 余分な + は、今までどおり読み飛ばす
        assertEquals(KeyStroke(KeyEvent.KEYCODE_SPACE, ctrl = true), KeyStroke.parse("Ctrl++Space"))
        assertEquals(KeyStroke(KeyEvent.KEYCODE_SPACE, ctrl = true), KeyStroke.parse("+Ctrl+Space+"))
    }

    @Test fun symbolMatchesTypedCharacterOnAnyLayout() {
        val map = composition("Ctrl+\\@\tCancel")
        val at = KeyStroke.ofChar('@'.code, ctrl = true)
        // US: Ctrl+Shift+2、JIS: Ctrl+@ (キーコードは AT)
        assertEquals(KeyAction.CANCEL, map.lookup(ImeState.COMPOSITION, KeyStroke(KeyEvent.KEYCODE_2, ctrl = true, shift = true), at))
        assertEquals(KeyAction.CANCEL, map.lookup(ImeState.COMPOSITION, KeyStroke(KeyEvent.KEYCODE_AT, ctrl = true), at))
        assertNull(map.lookup(ImeState.CONVERSION, KeyStroke(KeyEvent.KEYCODE_AT, ctrl = true), at))
        // 修飾キーが違えば合わない
        assertNull(map.lookup(ImeState.COMPOSITION, KeyStroke(KeyEvent.KEYCODE_2, shift = true), KeyStroke.ofChar('@'.code)))
        assertNull(map.lookup(ImeState.COMPOSITION, KeyStroke(KeyEvent.KEYCODE_2, ctrl = true, alt = true, shift = true),
            KeyStroke.ofChar('@'.code, ctrl = true, alt = true)))
        // テンキーの + も、同じ文字なら合う
        assertEquals(KeyAction.COMMIT, composition("Ctrl+\\+\tCommit").lookup(ImeState.COMPOSITION,
            KeyStroke(KeyEvent.KEYCODE_NUMPAD_ADD, ctrl = true), KeyStroke.ofChar('+'.code, ctrl = true)))
    }

    @Test fun onlySymbolCharactersMakeSymbolStrokes() {
        assertNull(KeyStroke.ofChar(0))
        for (c in "a9 \t\n¥（é") assertNull("$c", KeyStroke.ofChar(c.code))
        // デッドキー (KeyCharacterMap.COMBINING_ACCENT が付いた負の値)
        assertNull(KeyStroke.ofChar('`'.code or 0x80000000.toInt()))
    }

    @Test fun charactersAreLookedUpWithShiftAndNumLockOnly() {
        val kept = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_NUM_LOCK_ON
        val dropped = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_RIGHT_ON or
            KeyEvent.META_META_ON or KeyEvent.META_CAPS_LOCK_ON
        assertEquals(kept, KeyStroke.charMeta(kept or dropped))
        assertEquals(0, KeyStroke.charMeta(dropped))
    }

    @Test fun laterLineWinsBetweenPositionAndSymbol() {
        val position = "Ctrl+Shift+9"
        val symbol = "Ctrl+\\("
        fun action(vararg lines: String) = composition(*lines).lookup(ImeState.COMPOSITION, ctrlShift9, ctrlParen)
        assertEquals(KeyAction.CANCEL, action("$position\tCommit", "$symbol\tCancel"))
        assertEquals(KeyAction.COMMIT, action("$symbol\tCancel", "$position\tCommit"))
        // 同じキーを書き直した行は、間にある行より後になる
        assertEquals(KeyAction.CONVERT, action("$position\tCommit", "$symbol\tCancel", "$position\tConvert"))
        assertEquals(KeyAction.CONVERT, action("$symbol\tCommit", "$position\tCancel", "$symbol\tConvert"))
    }

    @Test fun userTableWinsOverDefaultInEitherStyle() {
        // 既定の表の最後の行と、ユーザーの表の最初の行が同じキーに当たる
        val position = "Ctrl+Shift+9"
        val symbol = "Ctrl+\\("
        for ((base, user) in listOf(position to symbol, symbol to position)) {
            val merged = composition("Space\tConvert", "Enter\tCommit", "$base\tCommit").overriddenBy(composition("$user\tCancel"))
            assertEquals("$base → $user", KeyAction.CANCEL, merged.lookup(ImeState.COMPOSITION, ctrlShift9, ctrlParen))
        }
    }

    @Test fun defaultToggleIsTheKeyThatTypesBacktick() {
        val altGrave = KeyStroke(KeyEvent.KEYCODE_GRAVE, alt = true)
        val altBacktick = KeyStroke.ofChar('`'.code, alt = true)
        val none = keyMap.overriddenBy(KeyMap.parse(ImeState.entries.joinToString("\n") { "$it\tAlt+Grave\tNone" }))
        for (s in ImeState.entries) {
            assertEquals(KeyAction.TOGGLE_MODE, keyMap.lookup(s, altGrave, altBacktick))
            // 位置だけが同じで ` が打たれないキーには合わない
            assertNull(keyMap.lookup(s, altGrave))
            assertEquals(KeyAction.NONE, none.lookup(s, altGrave, altBacktick))
        }
    }
}
