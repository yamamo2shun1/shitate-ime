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
        assertTrue(Learning.learnable("記者"))
        assertTrue(Learning.learnable("キシャ"))
        assertTrue(Learning.learnable("きしゃ"))
        assertFalse(Learning.learnable("kisya"))
        assertFalse(Learning.learnable("ｋｉｓｙａ"))
        assertFalse(Learning.learnable("ｷｼｬ"))
        assertFalse(Learning.learnable(""))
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
}
