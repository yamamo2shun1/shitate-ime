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
        for (text in listOf("Ctrl+Space", "Alt+Grave", "Ctrl+Shift+Left", "ZenkakuHankaku", "Enter", "A", "F12")) {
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

    @Test fun candidatePageKeysWhileConverting() {
        assertEquals(KeyAction.NEXT_CANDIDATE_PAGE, keyMap.lookup(ImeState.CONVERSION, KeyStroke.parse("PageDown")!!))
        assertEquals(KeyAction.PREV_CANDIDATE_PAGE, keyMap.lookup(ImeState.CONVERSION, KeyStroke.parse("PageUp")!!))
        assertNull(keyMap.lookup(ImeState.PRECOMPOSITION, KeyStroke.parse("PageDown")!!))
        val user = KeyMap.parse("Conversion\tCtrl+N\tNextCandidatePage")
        assertTrue(user.errors.isEmpty())
        assertEquals(KeyAction.NEXT_CANDIDATE_PAGE, user.lookup(ImeState.CONVERSION, KeyStroke.parse("Ctrl+N")!!))
    }
}
