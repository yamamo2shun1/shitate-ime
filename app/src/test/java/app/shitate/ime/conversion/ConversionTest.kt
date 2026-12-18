package app.shitate.ime.conversion

import org.junit.Assert.assertEquals
import org.junit.Test

class ConversionTest {
    @Test fun candidatesAreEngineThenHiraganaThenKatakana() {
        val c = Conversion.build("きしゃ", listOf("記者", "汽車", "貴社"))
        assertEquals(listOf("記者", "汽車", "貴社", "きしゃ", "キシャ"), c.candidates)
        assertEquals("記者", c.current)
    }

    @Test fun duplicatesAreRemovedKeepingOrder() {
        // エンジンがひらがなを返したときも 2 回出さない
        val c = Conversion.build("はし", listOf("橋", "はし", "箸", "橋"))
        assertEquals(listOf("橋", "はし", "箸", "ハシ"), c.candidates)
    }

    @Test fun noEngineCandidatesStillHasKana() {
        val c = Conversion.build("てすと", emptyList())
        assertEquals(listOf("てすと", "テスト"), c.candidates)
    }

    @Test fun nextAndPrevWrapAround() {
        val c = Conversion.build("あ", listOf("亜"))   // 亜, あ, ア
        c.next(); assertEquals("あ", c.current)
        c.next(); assertEquals("ア", c.current)
        c.next(); assertEquals("亜", c.current)
        c.prev(); assertEquals("ア", c.current)
        c.select(1); assertEquals("あ", c.current)
        c.select(99); assertEquals("あ", c.current)   // 範囲外は無視
    }

    @Test fun katakana() {
        // ゔ・小さい字・踊り字 (ゝゞ → ヽヾ) も直す。句読点と長音はそのまま
        assertEquals("ヴァイオリン、ヽヾー", Conversion.toKatakana("ゔぁいおりん、ゝゞー"))
        assertEquals("ABC123", Conversion.toKatakana("ABC123"))
    }
}
