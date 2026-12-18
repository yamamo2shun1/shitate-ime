package app.shitate.ime.keybind

import android.view.KeyEvent

/**
 * いま押している修飾キー (Ctrl・Shift・Alt・Meta) と、入っている Caps Lock。候補の帯に印を出すのに使う。
 *
 * キーの知らせに付いている修飾キーの状態 ([KeyEvent.getMetaState]) から作る。Android に依存するのは定数だけ (単体テストで確かめる)。
 */
data class Modifiers(
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
    val meta: Boolean = false,
    val capsLock: Boolean = false,
) {
    val isEmpty: Boolean get() = !ctrl && !shift && !alt && !meta && !capsLock

    /** 帯に出す名前 (Ctrl・Shift・Alt・Meta・Caps の順) */
    val labels: List<String>
        get() = buildList {
            if (ctrl) add("Ctrl")
            if (shift) add("Shift")
            if (alt) add("Alt")
            if (meta) add("Meta")
            if (capsLock) add("Caps")
        }

    companion object {
        val NONE = Modifiers()

        /**
         * キーの知らせから、その知らせの後の状態を作る。
         * 修飾キーを離した知らせ ([up] が true) では、知らせの状態にまだ離したキーが入っていることがあるので、そのキーの分を外す
         * (左右の印が無く、まとめた印だけのときは、その種類の印を外す)。
         * 左右の同じキーは片方でも押していれば押しているとみなす。
         */
        fun from(metaState: Int, keyCode: Int, up: Boolean): Modifiers {
            val released = if (up) keyCode else KeyEvent.KEYCODE_UNKNOWN
            fun held(left: Int, right: Int, any: Int, leftKey: Int, rightKey: Int): Boolean {
                var sides = metaState and (left or right)
                if (released == leftKey) sides = sides and left.inv()
                if (released == rightKey) sides = sides and right.inv()
                if (sides != 0) return true
                // 左右の印が無い (まとめた印だけの) とき: 離したのがこの種類のキーでなければ押している
                return metaState and any != 0 && released != leftKey && released != rightKey && (metaState and (left or right)) == 0
            }
            return Modifiers(
                ctrl = held(KeyEvent.META_CTRL_LEFT_ON, KeyEvent.META_CTRL_RIGHT_ON, KeyEvent.META_CTRL_ON,
                    KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT),
                shift = held(KeyEvent.META_SHIFT_LEFT_ON, KeyEvent.META_SHIFT_RIGHT_ON, KeyEvent.META_SHIFT_ON,
                    KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT),
                alt = held(KeyEvent.META_ALT_LEFT_ON, KeyEvent.META_ALT_RIGHT_ON, KeyEvent.META_ALT_ON,
                    KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT),
                meta = held(KeyEvent.META_META_LEFT_ON, KeyEvent.META_META_RIGHT_ON, KeyEvent.META_META_ON,
                    KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT),
                capsLock = metaState and KeyEvent.META_CAPS_LOCK_ON != 0,
            )
        }
    }
}
