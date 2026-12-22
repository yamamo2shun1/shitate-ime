package app.shitate.ime.conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictionsTest {
    @Test fun buildDropsEmptyDuplicatesAndPrefix() {
        val p = Predictions.build("こん", listOf("こんにちは", "", "こん", "今度", "こんにちは", "こんばんは"))
        assertEquals(listOf("こんにちは", "今度", "こんばんは"), p.items)
        assertEquals(-1, p.index)
        assertNull(p.selected)
    }

    @Test fun buildLimitsCount() {
        val p = Predictions.build("あ", (1..20).map { "あ$it" }, max = 3)
        assertEquals(listOf("あ1", "あ2", "あ3"), p.items)
    }

    @Test fun buildKeepsPredictionsBehindCaseForms() {
        val head = EnglishWords.caseForms("goo")
        val words = (1..12).map { "good$it" }
        val p = Predictions.build("goo", head + words, head.size + 9)
        assertEquals(listOf("Goo", "GOO") + words.take(9), p.items)   // 予測の 9 個は減らず、並びも同じ
    }

    @Test fun nextWrapsThroughReading() {
        val p = Predictions.build("こん", listOf("こんにちは", "今度"))
        p.next(); assertEquals("こんにちは", p.selected)
        p.next(); assertEquals("今度", p.selected)
        p.next(); assertNull(p.selected)   // 読みのままに戻る
        p.next(); assertEquals("こんにちは", p.selected)
    }

    @Test fun prevFromReadingGoesToLast() {
        val p = Predictions.build("こん", listOf("こんにちは", "今度"))
        p.prev(); assertEquals("今度", p.selected)
        p.prev(); assertEquals("こんにちは", p.selected)
        p.prev(); assertNull(p.selected)
    }

    @Test fun selectAndClear() {
        val p = Predictions.build("こん", listOf("こんにちは", "今度"))
        p.select(1); assertEquals("今度", p.selected)
        p.select(5); assertEquals("今度", p.selected)   // 範囲の外は無視
        p.clearSelection(); assertNull(p.selected)
    }

    @Test fun emptyIgnoresMoves() {
        val p = Predictions.EMPTY
        p.next(); p.prev()
        assertTrue(p.isEmpty)
        assertNull(p.selected)
    }

    @Test fun withoutKeepsTheSelection() {
        val p = Predictions.build("がく", listOf("学習", "学生", "額"))
        p.select(2)
        val q = p.without("学習")
        assertEquals(listOf("学生", "額"), q.items)
        assertEquals("額", q.selected)
        assertNull(p.without("額").selected)   // 選んでいた候補を除いたら、読みのまま
        assertEquals(listOf("学習", "学生", "額"), p.items)   // 元の予測は変えない
    }
}
