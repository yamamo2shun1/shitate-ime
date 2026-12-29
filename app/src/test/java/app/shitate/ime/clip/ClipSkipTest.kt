package app.shitate.ime.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipSkipTest {
    @Test fun leavingSkippedFieldReturnsWhenItStarted() {
        val s = ClipSkip()
        assertFalse(s.active)
        assertNull(s.start(skip = true, now = 1000))
        assertTrue(s.active)
        assertEquals(1000L, s.start(skip = false, now = 2000))
        assertFalse(s.active)
    }

    @Test fun movingBetweenSkippedFieldsKeepsFirstStart() {
        val s = ClipSkip()
        s.start(skip = true, now = 1000)
        // 別の残さない欄に移っても、同じ欄の入力をやり直しても、最初に入った時刻のまま
        assertNull(s.start(skip = true, now = 2000))
        assertNull(s.start(skip = true, now = 3000))
        assertEquals(1000L, s.start(skip = false, now = 4000))
        // 入り直したら、その時刻から
        s.start(skip = true, now = 5000)
        assertEquals(5000L, s.start(skip = false, now = 6000))
    }

    @Test fun movingBetweenOtherFieldsReturnsNothing() {
        val s = ClipSkip()
        // 欄の無い画面から、ふつうの欄へ移る
        assertNull(s.start(skip = false, now = 1000))
        assertNull(s.start(skip = false, now = 2000))
        // 残さない欄を離れた後も、返すのは 1 度だけ
        s.start(skip = true, now = 3000)
        assertEquals(3000L, s.start(skip = false, now = 4000))
        assertNull(s.start(skip = false, now = 5000))
    }

    /** 残さない欄で A をコピーし、その知らせが届く前に欄の無い画面へ移る */
    @Test fun lateNoticeAfterLeavingIsIgnored() {
        val s = ClipSkip()
        val h = ClipHistory()
        s.start(skip = true, now = 1000)
        val since = s.start(skip = false, now = 2000)!!
        // A (1500) は欄に入った後のコピーなので、離れたとき (2000) までの印を付ける
        assertTrue(1500 >= since)
        assertFalse(s.active)
        assertFalse(h.add("A", 2100, copiedAt = 1500, ignoreUpTo = 2000))
        // 続けてふつうの欄へ移っても拾わない
        assertNull(s.start(skip = false, now = 2200))
        assertFalse(h.addIfMissing("A", 1500, 2300, ignoreUpTo = 2000))
        // 移った後のコピーは入る
        assertTrue(h.add("B", 2500, copiedAt = 2400, ignoreUpTo = 2000))
        assertEquals(listOf("B"), h.items.map { it.text })
    }
}
