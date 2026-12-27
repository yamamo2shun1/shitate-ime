package app.shitate.ime.conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningTest {
    @Test fun recordMakesNewestTop() {
        val l = Learning()
        assertNull(l.top("きしゃ"))
        l.record("きしゃ", "汽車", 10)
        assertEquals("汽車", l.top("きしゃ"))
        l.record("きしゃ", "記者", 11)
        assertEquals("記者", l.top("きしゃ"))
        l.record("きしゃ", "汽車", 12)
        assertEquals(listOf("汽車", "記者"), l.surfaces("きしゃ"))
    }

    @Test fun orderPutsLearnedFirst() {
        val l = Learning()
        l.record("きしゃ", "汽車", 1)
        assertEquals(listOf("汽車", "記者", "貴社"), l.order("きしゃ", listOf("記者", "汽車", "貴社")))
        // 覚えていない読みはそのまま
        assertEquals(listOf("a", "b"), l.order("ほか", listOf("a", "b")))
    }

    @Test fun surfacesPerReadingAreCapped() {
        val l = Learning()
        for (i in 1..7) l.record("か", "字$i", i)
        assertEquals(Learning.MAX_SURFACES, l.surfaces("か").size)
        assertEquals("字7", l.top("か"))
    }

    @Test fun evictsLeastUsedOldest() {
        val l = Learning(maxReadings = 2)
        l.record("あ", "亜", 1)
        l.record("あ", "亜", 5)   // 2 回
        l.record("い", "胃", 2)   // 1 回・古い
        l.record("う", "鵜", 3)   // あふれる: い を捨てる
        assertTrue(l.contains("あ"))
        assertFalse(l.contains("い"))
        assertTrue(l.contains("う"))
    }

    @Test fun completionsByRecency() {
        val l = Learning()
        l.record("こんど", "今度", 1)
        l.record("こんにちは", "今日は", 3)
        l.record("こん", "紺", 5)        // 打った読みと同じ長さは予測に出さない
        l.record("かんじ", "漢字", 9)
        assertEquals(listOf("今日は", "今度"), l.completions("こん", 5))
        assertEquals(listOf("今日は"), l.completions("こん", 1))
    }

    @Test fun serializeRoundTrip() {
        val l = Learning()
        l.record("きしゃ", "記者", 3)
        l.record("きしゃ", "汽車", 4)
        l.record("かんじ", "漢字", 5)
        val r = Learning.parse(l.serialize())
        assertEquals(2, r.size)
        assertEquals(listOf("汽車", "記者"), r.surfaces("きしゃ"))
        assertEquals("漢字", r.top("かんじ"))
    }

    @Test fun parseSkipsBrokenLines() {
        val r = Learning.parse("# head\nきしゃ\t2\t3\t記者\nこわれ\tx\t1\t壊\nたりない\t1\t2\n\nかんじ\t1\t1\t漢字\t漢字\n")
        assertEquals(2, r.size)
        assertEquals(listOf("漢字"), r.surfaces("かんじ"))
    }

    @Test fun recordIgnoresTabsAndEmpty() {
        val l = Learning()
        l.record("", "x", 1)
        l.record("あ", "", 1)
        l.record("あ", "a\tb", 1)
        assertEquals(0, l.size)
    }

    @Test fun learnable() {
        for (s in listOf("記者", "キシャ", "きしゃ")) assertTrue(s, Learning.learnable("きしゃ", s))
        for (s in listOf("kisya", "ｋｉｓｙａ", "ｷｼｬ", "")) assertFalse(s, Learning.learnable("きしゃ", s))
    }

    @Test fun symbolsAreLearnableForKanaReadings() {
        for (s in listOf("：", ":", "！", "！？", "（）", "→")) assertTrue(s, Learning.learnable("きごう", s))
        // 英字か数字を含む・空白だけは覚えない
        for (s in listOf("ＵＳＢ", "C++", "10%", "１０％", " ", "\u3000")) assertFalse(s, Learning.learnable("きごう", s))
        // 読みにひらがなが無い: 記号の形を変えただけ
        assertFalse(Learning.learnable("ー", "-"))
        assertFalse(Learning.learnable("！", "!"))
    }

    @Test fun topForHeadSkipsSymbols() {
        val l = Learning()
        assertNull(l.topForHead("ころん"))
        l.record("ころん", "：", 1)
        assertEquals("：", l.top("ころん"))
        assertNull(l.topForHead("ころん"))
        l.record("ころん", "転ん", 2)
        l.record("ころん", "：", 3)
        assertEquals("：", l.top("ころん"))
        assertEquals("転ん", l.topForHead("ころん"))
        // 英数記号の範囲の外の記号は、今までどおり当てる
        l.record("やじるし", "→", 1)
        assertEquals("→", l.topForHead("やじるし"))
    }

    @Test fun snapshotRestoresBeforeRecord() {
        val l = Learning()
        l.record("きしゃ", "記者", 1)
        val snap = l.snapshot(listOf("きしゃ", "きた"))
        l.record("きしゃ", "汽車", 2)
        l.record("きた", "来た", 2)
        l.restore(snap)
        assertEquals(listOf("記者"), l.surfaces("きしゃ"))
        assertEquals(false, l.contains("きた"))
        // 回数も戻っている (保存の形で見る)
        assertEquals(true, l.serialize().contains("きしゃ\t1\t1\t記者"))
    }

    // ---- 忘れる ----

    @Test fun forgetRemovesOneSurfaceAndThenTheReading() {
        val l = Learning()
        l.record("きしゃ", "汽車", 1)
        l.record("きしゃ", "記者", 2)
        assertTrue(l.has("きしゃ", "記者"))
        assertTrue(l.forget("きしゃ", "記者"))
        assertEquals("汽車", l.top("きしゃ"))
        assertFalse(l.forget("きしゃ", "記者"))   // もう覚えていない
        assertTrue(l.forget("きしゃ", "汽車"))
        assertFalse(l.contains("きしゃ"))         // 表記が無くなれば読みごと忘れる
        assertFalse(l.forget("ない", "無い"))
    }

    @Test fun forgetCompletionRemovesFromReadingsWithThePrefix() {
        val l = Learning()
        l.record("がくしゅう", "学習", 1)
        l.record("がくせい", "学生", 1)
        l.record("en:hello", "Hello", 1)
        assertTrue(l.hasCompletion("がく", "学習"))
        assertFalse(l.hasCompletion("がく", "額"))
        assertTrue(l.forgetCompletion("がく", "学習"))
        assertEquals(listOf("学生"), l.completions("がく", 5))
        assertFalse(l.contains("がくしゅう"))
        // 英単語は大文字・小文字を区別しないで探せる
        assertFalse(l.hasCompletion("en:hel", "HELLO"))
        assertTrue(l.hasCompletion("en:hel", "HELLO", ignoreCase = true))
        assertTrue(l.forgetCompletion("en:hel", "HELLO", ignoreCase = true))
        assertFalse(l.contains("en:hello"))
        // 読みが空なら何もしない
        assertFalse(l.forgetCompletion("", "学生"))
        assertTrue(l.contains("がくせい"))
    }

    /** AI 学習を使うとき: 覚えた表記の中にエンジンの 1 位があればそれ、無ければ最後に選んだもの */
    @Test fun engineTopWinsOnlyAmongLearned() {
        val l = Learning()
        assertEquals(null, l.top("さくせい", "作成"))
        l.record("さくせい", "作製", 1)
        assertEquals("作製", l.top("さくせい", "作成"))
        l.record("さくせい", "作成", 2)
        l.record("さくせい", "作製", 3)
        assertEquals("作製", l.top("さくせい"))
        assertEquals("作成", l.top("さくせい", "作成"))
        assertEquals("作製", l.top("さくせい", "鑿井"))
        assertEquals(listOf("作成", "作製", "鑿井"), l.order("さくせい", listOf("鑿井", "作成"), "作成"))
        assertEquals(listOf("作製", "作成", "鑿井"), l.order("さくせい", listOf("鑿井", "作成")))
        // 頭の語では、英数記号だけのものは除いたまま
        l.record("ころん", "転ん", 1)
        l.record("ころん", "：", 2)
        assertEquals("転ん", l.topForHead("ころん", "："))
        assertEquals("転ん", l.topForHead("ころん", "転ん"))
    }

    @Test fun aiLearnableSurfaces() {
        for (s in listOf("作製", "かな", "カナ", "2026年")) assertEquals(s, true, Learning.aiLearnable(s))
        for (s in listOf("", "：", ":", "2026", "ＡＢＣ", "ｶﾅ", "ｶﾅと")) assertEquals(s, false, Learning.aiLearnable(s))
    }
}
