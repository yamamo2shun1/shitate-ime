package app.shitate.ime.keybind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PassedKeysTest {
    private val keys = PassedKeys()

    /** 欄の中身が [text]、カーソルが [cursor] の欄が始まった */
    private fun start(text: String, cursor: Int = text.length, now: Long = 100, app: String = APP, end: Int = cursor): String? =
        keys.take(app, cursor, end, now) { n -> text.substring(0, cursor).takeLast(n) }

    private fun type(text: String, now: Long = 0) = text.forEach { keys.add(it, APP, now) }

    // ---- 受け直す (実機の記録と同じ並び) ----

    @Test fun emptyField() {
        type("c")
        keys.moved(0, 0, 1, 1)
        keys.keepFor(APP)   // 文字の欄の前に、欄の無い始まりが 1 回挟まる
        assertEquals("c", start("c"))
    }

    @Test fun fieldWithText() {
        type("c")
        keys.moved(5, 5, 6, 6)
        assertEquals("c", start("あbcdec"))
    }

    @Test fun middleOfText() {
        type("c")
        keys.moved(2, 2, 3, 3)
        assertEquals("c", start("abcde", cursor = 3))
    }

    @Test fun twoCharsTogether() {
        type("k")
        keys.moved(0, 0, 1, 1)
        type("a", now = 50)
        keys.moved(1, 1, 2, 2)
        assertEquals("ka", start("ka"))
    }

    @Test fun twoCharsInOneNotice() {
        type("ka")
        keys.moved(3, 3, 5, 5)
        assertEquals("ka", start("abcka"))
    }

    @Test fun maxChars() {
        type("a".repeat(PassedKeys.MAX_CHARS))
        keys.moved(0, 0, PassedKeys.MAX_CHARS, PassedKeys.MAX_CHARS)
        assertEquals("a".repeat(PassedKeys.MAX_CHARS), start("a".repeat(PassedKeys.MAX_CHARS)))
    }

    // ---- 受け直さない ----

    /** キーが欄を選んだだけで、もとの末尾がたまたま同じ字 */
    @Test fun sameTailWithoutInsertion() {
        type("c")
        assertNull(start("abc"))
    }

    /** もともと打った字と同じ 1 字だけの欄を、文字のショートカットで選んだ */
    @Test fun sameSingleCharWithoutInsertion() {
        type("a")
        assertNull(start("a"))
    }

    @Test fun nothingTyped() {
        keys.moved(0, 0, 1, 1)
        assertNull(start("c"))
    }

    @Test fun onlyPartInserted() {
        type("ka")
        keys.moved(0, 0, 1, 1)
        assertNull(start("k"))
    }

    @Test fun movedMoreThanTyped() {
        type("c")
        keys.moved(0, 0, 3, 3)
        assertNull(start("abc"))
    }

    @Test fun noticesNotConnected() {
        type("ka")
        keys.moved(0, 0, 1, 1)
        keys.moved(4, 4, 5, 5)
        assertNull(start("abcka"))
    }

    @Test fun movedBack() {
        type("ka")
        keys.moved(3, 3, 6, 6)
        keys.moved(6, 6, 5, 5)
        assertNull(start("abcka"))
    }

    @Test fun unknownPosition() {
        type("c")
        keys.moved(-1, -1, 0, 0)
        assertNull(start("c"))
        type("c")
        keys.moved(0, 0, -1, -1)
        assertNull(start("c"))
    }

    @Test fun rangeSelected() {
        type("c")
        keys.moved(0, 2, 3, 3)
        assertNull(start("abc"))
        type("c")
        keys.moved(2, 2, 3, 5)
        assertNull(start("abcde", cursor = 3))
        type("c")
        keys.moved(2, 2, 3, 3)
        assertNull(start("abcde", cursor = 3, end = 5))
    }

    @Test fun cursorNotAtLastNotice() {
        type("c")
        keys.moved(0, 0, 1, 1)
        assertNull(start("cc"))
    }

    @Test fun differentText() {
        type("c")
        keys.moved(0, 0, 1, 1)
        assertNull(start("x"))
    }

    @Test fun differentCase() {
        type("c")
        keys.moved(0, 0, 1, 1)
        assertNull(start("C"))
    }

    @Test fun textNotReadable() {
        type("c")
        keys.moved(0, 0, 1, 1)
        assertNull(keys.take(APP, 1, 1, 100) { null })
    }

    @Test fun expired() {
        type("c")
        keys.moved(0, 0, 1, 1)
        assertNull(start("c", now = PassedKeys.EXPIRE_MS + 1))
    }

    @Test fun expiredCharsAreNotJoined() {
        type("x")
        keys.moved(0, 0, 1, 1)
        val later = PassedKeys.EXPIRE_MS + 1
        type("c", now = later)
        keys.moved(1, 1, 2, 2)
        assertEquals("c", start("xc", now = later + 10))
    }

    /** 字数を超えたら、続けて打っても末尾の一部だけを受け直さない */
    @Test fun tooManyChars() {
        val n = PassedKeys.MAX_CHARS + 1
        type("a".repeat(n))
        keys.moved(0, 0, n, n)
        type("ka", now = 50)
        keys.moved(n, n, n + 2, n + 2)
        assertNull(start("a".repeat(n) + "ka"))
    }

    @Test fun otherApp() {
        type("c")
        keys.moved(0, 0, 1, 1)
        assertNull(start("c", app = "other"))
        type("c")
        keys.moved(0, 0, 1, 1)
        keys.keepFor("other")
        assertNull(start("c"))
    }

    @Test fun cleared() {
        type("c")
        keys.moved(0, 0, 1, 1)
        keys.clear()
        assertNull(start("c"))
    }

    /** 判断は 1 回だけ。受け直しても、受け直さなくても、次の欄には持ち越さない */
    @Test fun usedOnce() {
        type("c")
        keys.moved(0, 0, 1, 1)
        assertEquals("c", start("c"))
        assertNull(start("c"))
        type("c")
        keys.moved(0, 0, 1, 1)
        assertNull(start("x"))
        assertNull(start("c"))
    }

    /** 条件が合わないときは、欄の中身を読みに行かない */
    @Test fun doesNotReadWhenNotNeeded() {
        var read = false
        type("c")
        keys.take(APP, 1, 1, 100) { read = true; "c" }
        assertFalse(read)
    }

    private companion object {
        const val APP = "app"
    }
}
