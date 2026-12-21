package app.shitate.ime.conversion

import app.shitate.ime.conversion.Reconversion.Piece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReconversionTest {

    private fun history() = Reconversion().apply {
        record(listOf(Piece("きしゃの", "貴社の"), Piece("きしゃが", "記者が"), Piece("きた", "来た")))
        record(listOf(Piece("きょうは", "今日は"), Piece("はれ", "晴れ")))
    }

    @Test fun readingOfContiguousPieces() {
        val h = history()
        assertEquals("きしゃのきしゃがきた", h.readingOf("貴社の記者が来た"))
        assertEquals("きしゃがきた", h.readingOf("記者が来た"))
        assertEquals("きょうは", h.readingOf("今日は"))
        // 文節の途中で切れる・確定をまたぐものは分からない
        assertNull(h.readingOf("社の記者"))
        assertNull(h.readingOf("来た今日は"))
    }

    @Test fun readingOfKana() {
        val h = history()
        assertEquals("きしゃ", h.readingOf("きしゃ"))
        assertEquals("きしゃ", h.readingOf("キシャ"))
        assertEquals("らーめん", h.readingOf("ラーメン"))
        assertNull(h.readingOf("ﾗｰﾒﾝ"))
        assertNull(h.readingOf("abc"))
        assertNull(h.readingOf(""))
    }

    @Test fun newestCommitWins() {
        val h = Reconversion()
        h.record(listOf(Piece("かみ", "紙")))
        h.record(listOf(Piece("し", "紙")))
        assertEquals("し", h.readingOf("紙"))
        h.removeLast()
        assertEquals("かみ", h.readingOf("紙"))
    }

    @Test fun lastBeforeCursor() {
        val h = history()
        assertEquals(Piece("きょうははれ", "今日は晴れ"), h.lastBefore("貴社の記者が来た。今日は晴れ"))
        assertNull(h.lastBefore("今日は晴れ。"))
        assertNull(Reconversion().lastBefore("今日は"))
    }

    @Test fun lastAroundCursor() {
        val h = history()
        // いちばん新しい確定が括弧の対でない
        assertNull(h.lastAround("今日は", "晴れ"))
        h.record(listOf(Piece("かっこ", "「」")))
        assertEquals(Piece("かっこ", "「」"), h.lastAround("今日は「", "」"))
        assertNull(h.lastAround("今日は「あ", "」"))
        assertNull(h.lastAround("今日は「」", ""))
        assertNull(Reconversion().lastAround("「", "」"))
    }

    @Test fun keepsOnlyRecentCommits() {
        val h = Reconversion(maxCommits = 2)
        h.record(listOf(Piece("いち", "一")))
        h.record(listOf(Piece("に", "二")))
        h.record(listOf(Piece("さん", "三")))
        h.record(listOf(Piece("", "空")))   // 空の読みは入れない
        assertEquals(2, h.size)
        assertNull(h.readingOf("一"))
        assertEquals("さん", h.readingOf("三"))
    }
}
