package app.shitate.ime.keybind

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModifiersTest {
    private val ctrlL = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
    private val shiftL = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
    private val shiftR = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_RIGHT_ON

    @Test fun pressingShowsModifier() {
        val m = Modifiers.from(ctrlL, KeyEvent.KEYCODE_CTRL_LEFT, up = false)
        assertEquals(listOf("Ctrl"), m.labels)
    }

    @Test fun releasingRemovesOnlyThatKey() {
        // Ctrl と Shift を押していて Shift を離した: 知らせの状態にはまだ Shift が入っている
        val m = Modifiers.from(ctrlL or shiftL, KeyEvent.KEYCODE_SHIFT_LEFT, up = true)
        assertEquals(listOf("Ctrl"), m.labels)
    }

    @Test fun otherSideStillHeld() {
        // 左右の Shift を押していて左を離した
        val m = Modifiers.from(shiftL or shiftR, KeyEvent.KEYCODE_SHIFT_LEFT, up = true)
        assertEquals(listOf("Shift"), m.labels)
    }

    @Test fun combinedFlagOnly() {
        // 左右の印が無いキーボード: まとめた印だけ
        assertEquals(listOf("Alt"), Modifiers.from(KeyEvent.META_ALT_ON, KeyEvent.KEYCODE_ALT_LEFT, up = false).labels)
        assertTrue(Modifiers.from(KeyEvent.META_ALT_ON, KeyEvent.KEYCODE_ALT_LEFT, up = true).isEmpty)
        // 別のキーを離しても残る
        assertEquals(listOf("Alt"), Modifiers.from(KeyEvent.META_ALT_ON or shiftL, KeyEvent.KEYCODE_SHIFT_LEFT, up = true).labels)
    }

    @Test fun ordinaryKeyKeepsState() {
        // Ctrl を押したまま C を押して離した
        val m = Modifiers.from(ctrlL, KeyEvent.KEYCODE_C, up = true)
        assertEquals(listOf("Ctrl"), m.labels)
    }

    @Test fun capsLockAndMetaInOrder() {
        val state = KeyEvent.META_CAPS_LOCK_ON or KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON or shiftL or ctrlL or
            KeyEvent.META_ALT_ON or KeyEvent.META_ALT_RIGHT_ON
        assertEquals(listOf("Ctrl", "Shift", "Alt", "Meta", "Caps"), Modifiers.from(state, KeyEvent.KEYCODE_A, up = false).labels)
    }

    @Test fun capsLockStaysAfterRelease() {
        val m = Modifiers.from(KeyEvent.META_CAPS_LOCK_ON, KeyEvent.KEYCODE_CAPS_LOCK, up = true)
        assertEquals(listOf("Caps"), m.labels)
    }

    @Test fun nothingHeld() {
        assertTrue(Modifiers.from(0, KeyEvent.KEYCODE_A, up = false).isEmpty)
        assertEquals(Modifiers.NONE, Modifiers.from(0, KeyEvent.KEYCODE_A, up = true))
    }
}
