package app.shitate.ime.conversion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CursorWatchTest {
    private val watch = CursorWatch()

    /** 確定の後、知らせが届いて落ち着いてから、別の場所をタップした */
    @Test fun noticesMovesWithoutWriting() {
        watch.wrote(1000)
        assertFalse(watch.moved(10, 1010))
        assertFalse("同じ場所の知らせ", watch.moved(10, 3000))
        assertTrue(watch.moved(6, 5000))
        assertFalse("動いた先で落ち着いた", watch.moved(6, 6000))
        assertTrue(watch.moved(10, 7000))
    }

    /** 続けて書いた分の知らせが、後の書き込みより遅れて届いても、動いたとみなさない */
    @Test fun lateNoticesOfOurWritesAreNotMoves() {
        watch.wrote(1000)
        watch.wrote(1040)
        assertFalse(watch.moved(10, 1050))
        assertFalse(watch.moved(11, 1060))
        // 遅い端末: 初めの知らせは、いつ届いても書いた分とみなす
        watch.wrote(2000)
        assertFalse(watch.moved(14, 4000))
        assertTrue(watch.moved(3, 6000))
        // ⌫ を押したまま
        for (i in 0 until 20) {
            watch.wrote(7000L + i * 50)
            if (i > 0) assertFalse(watch.moved(40 - i, 7010L + i * 50))
        }
    }

    /** 入力中・変換中は、変換前の文字列と一緒にカーソルが動く */
    @Test fun composingMovesTheCursor() {
        watch.wrote(1000)
        assertFalse(watch.moved(10, 1010))
        watch.composing()
        assertFalse("入力をやめて、変換前の文字列が消えた", watch.moved(9, 5000))
        assertTrue(watch.moved(2, 6000))
    }
}
