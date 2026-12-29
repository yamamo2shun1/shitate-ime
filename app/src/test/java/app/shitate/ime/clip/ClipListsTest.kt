package app.shitate.ime.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipListsTest {
    @Test fun escapesAndUnescapes() {
        val s = "#1\tA\\B\nC #2"
        val e = ClipText.escape(s)
        assertEquals("\\#1\\tA\\\\B\\nC #2", e)
        assertFalse(e.contains('\n'))
        assertEquals(s, ClipText.unescape(e))
        assertEquals("a\nb", ClipText.unescape(ClipText.escape("a\r\nb")))
    }

    @Test fun previewsOnOneLine() {
        assertEquals("a⏎b", ClipText.preview(" a\nb \n", 10))
        assertEquals("abc…", ClipText.preview("abcdef", 3))
    }

    @Test fun phrasesAddEditMove() {
        val p = PhraseList()
        assertNull(p.add("お世話になっております。"))
        assertNull(p.add("よろしくお願いします。"))
        assertEquals(PhraseList.Problem.DUPLICATE, p.add("よろしくお願いします。"))
        assertEquals(PhraseList.Problem.EMPTY, p.add("  "))
        assertEquals(PhraseList.Problem.TOO_LONG, p.add("あ".repeat(PhraseList.MAX_LENGTH + 1)))
        assertEquals(PhraseList.Problem.DUPLICATE, p.replace("お世話になっております。", "よろしくお願いします。"))
        assertNull(p.replace("お世話になっております。", "お世話になります。"))
        assertTrue(p.move("よろしくお願いします。") { 0 })
        assertEquals(listOf("よろしくお願いします。", "お世話になります。"), p.items)
        assertTrue(p.remove("よろしくお願いします。"))
        assertEquals(listOf("お世話になります。"), p.items)
    }

    @Test fun phrasesAreFoundByText() {
        val p = PhraseList(listOf("a", "b", "c"))
        assertTrue(p.move("c") { it - 1 })
        assertEquals(listOf("a", "c", "b"), p.items)
        assertTrue(p.move("a") { it + 1 })
        assertEquals(listOf("c", "a", "b"), p.items)
        // 端からは、はみ出さない
        assertTrue(p.move("c") { it - 1 })
        assertTrue(p.move("b") { it + 1 })
        assertEquals(listOf("c", "a", "b"), p.items)
        // 無い文なら何も変えない
        assertEquals(PhraseList.Problem.MISSING, p.replace("無い", "d"))
        assertFalse(p.remove("無い"))
        assertFalse(p.move("無い") { 0 })
        assertEquals(listOf("c", "a", "b"), p.items)
    }

    @Test fun phrasesRoundTrip() {
        val p = PhraseList(listOf("1 行目\n2 行目", "#タグ", "a\tb"))
        val parsed = PhraseList.parse(p.serialize())
        assertEquals(p.items, parsed.phrases.items)
        assertEquals(0, parsed.skipped)
        val other = PhraseList.parse("a\n# コメント\n\nb\na\n")
        assertEquals(listOf("a", "b"), other.phrases.items)
        assertEquals(1, other.skipped)
        assertEquals(1, PhraseList(listOf("a")).merge(other.phrases))
    }

    @Test fun historyKeepsNewestAndDropsOld() {
        val h = ClipHistory()
        assertTrue(h.add("a", 0))
        assertTrue(h.add("b", 1000))
        assertTrue(h.add("a", 2000))
        assertEquals(listOf("a", "b"), h.items.map { it.text })
        assertFalse(h.add(" ", 3000))
        // 1 時間たった固定していないものは消す
        h.setPinned("b", true)
        assertTrue(h.trim(2000 + ClipHistory.KEEP_MS + 1))
        assertEquals(listOf("b"), h.items.map { it.text })
        // 固定したものは数えずに、固定していないものは 20 件まで
        for (i in 1..25) h.add("x$i", 5000L + i)
        assertEquals(ClipHistory.MAX_UNPINNED + 1, h.size)
        assertEquals("x25", h.items[0].text)
        assertTrue(h.items.any { it.text == "b" && it.pinned })
        // 固定したものをもう一度コピーしても固定のまま
        h.add("b", 9000)
        assertTrue(h.items[0].pinned)
        h.remove("b")
        assertFalse(h.items.any { it.text == "b" })
    }

    @Test fun historyAddsMissingCopyByTime() {
        val h = ClipHistory()
        h.add("old", 1000)
        h.add("new", 5000)
        // すでにあるものは動かさない
        assertFalse(h.addIfMissing("old", 9000, 9000))
        assertEquals(listOf("new", "old"), h.items.map { it.text })
        // 時刻の順の場所に入る
        assertTrue(h.addIfMissing("mid", 3000, 9000))
        assertEquals(listOf("new", "mid", "old"), h.items.map { it.text })
        assertTrue(h.addIfMissing("latest", 8000, 9000))
        assertEquals("latest", h.items[0].text)
        // 1 時間より前のコピーは足さない。先の時刻はいまにそろえる
        assertFalse(h.addIfMissing("stale", 0, ClipHistory.KEEP_MS + 9000))
        assertTrue(h.addIfMissing("future", 99999, 10000))
        assertEquals(10000L, h.items[0].time)
    }

    @Test fun historyAddIgnoresLateNoticeOfClearedCopy() {
        val h = ClipHistory()
        // 履歴を消した時刻 (5000) までにコピーしたものの知らせが遅れて届いても足さない
        assertFalse(h.add("cleared", 9000, copiedAt = 4000, ignoreUpTo = 5000))
        assertFalse(h.add("same time", 9000, copiedAt = 5000, ignoreUpTo = 5000))
        assertEquals(0, h.size)
        // コピーした時刻が分からないものは、消したコピーかもしれないので足さない
        assertFalse(h.add("unknown time", 9000, copiedAt = 0, ignoreUpTo = 5000))
        assertEquals(0, h.size)
        // その後のコピーと、消したことが無いときの時刻が分からないものは足す
        assertTrue(h.add("later", 9000, copiedAt = 6000, ignoreUpTo = 5000))
        assertTrue(h.add("unknown time", 9000, copiedAt = 0, ignoreUpTo = 0))
        assertEquals(listOf("unknown time", "later"), h.items.map { it.text })
    }

    @Test fun historyIgnoresCopiesUpToTime() {
        val h = ClipHistory()
        // 履歴を消した時刻 (5000) までにコピーしたものは、クリップボードに残っていても拾わない
        assertFalse(h.addIfMissing("cleared", 4000, 9000, ignoreUpTo = 5000))
        assertFalse(h.addIfMissing("same time", 5000, 9000, ignoreUpTo = 5000))
        assertEquals(0, h.size)
        // その後のコピーは拾う
        assertTrue(h.addIfMissing("later", 6000, 9000, ignoreUpTo = 5000))
        assertEquals(listOf("later"), h.items.map { it.text })
    }

    @Test fun historyRoundTrip() {
        val h = ClipHistory(listOf(ClipHistory.Item("a\nb", 10, true), ClipHistory.Item("c", 5)))
        val back = ClipHistory.parse(h.serialize() + "broken line\n")
        assertEquals(h.items, back.items)
    }
}
