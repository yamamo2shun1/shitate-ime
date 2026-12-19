package app.shitate.ime.conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhrasesTest {
    // 品詞 ID: 0 = 自立語、1 = 付属語、2 = 接頭、3 = サ変接続の名詞、4 = サ変の動詞
    private val cls = Phrases.classOf("01234")
    private fun w(r: String, s: String, id: Int) = Phrases.Word(r, s, id, id)

    @Test fun particlesAttachToPreviousWord() {
        val words = listOf(w("きょう", "今日", 0), w("は", "は", 1), w("いい", "いい", 0), w("てんき", "天気", 0), w("です", "です", 1), w("ね", "ね", 1))
        assertEquals(
            listOf(Phrase("きょうは", "今日は"), Phrase("いい", "いい"), Phrase("てんきですね", "天気ですね")),
            Phrases.group(words, cls),
        )
    }

    @Test fun prefixJoinsNextWordAndPunctuationAttaches() {
        val words = listOf(w("お", "お", 2), w("ちゃ", "茶", 0), w("を", "を", 1), w("。", "。", 0))
        assertEquals(listOf(Phrase("おちゃを。", "お茶を。")), Phrases.group(words, cls))
    }

    @Test fun headWordIsBeforeAttachedWords() {
        val words = listOf(w("お", "お", 2), w("ちゃ", "茶", 0), w("を", "を", 1), w("。", "。", 0))
        val p = Phrases.group(words, cls).single()
        assertEquals(3, p.headReading)   // おちゃ (接頭詞も頭の語に入れる)
        assertEquals(2, p.headSurface)   // お茶
        assertEquals("を。", p.tail)
        val suru = Phrases.group(listOf(w("べんきょう", "勉強", 3), w("する", "する", 4)), cls).single()
        assertEquals("する", suru.tail)
        assertEquals(5, suru.headReading)
        // 付属語が無い文節は全体が頭の語
        val noun = Phrases.group(listOf(w("ほん", "本", 0)), cls).single()
        assertEquals("", noun.tail)
        assertEquals(2, noun.headReading)
    }

    @Test fun suruVerbAttachesToSahenNoun() {
        val words = listOf(w("べんきょう", "勉強", 3), w("する", "する", 4))
        assertEquals(listOf(Phrase("べんきょうする", "勉強する")), Phrases.group(words, cls))
    }

    @Test fun suruVerbAfterOrdinaryNounIsItsOwnPhrase() {
        val words = listOf(w("ほん", "本", 0), w("する", "する", 4))
        assertEquals(2, Phrases.group(words, cls).size)
    }

    @Test fun passThroughWordsStayTogether() {
        val words = listOf(w("abc", "abc", 0), w("123", "123", 0), w("を", "を", 1))
        assertEquals(listOf(Phrase("abc123を", "abc123を")), Phrases.group(words, cls))
    }

    @Test fun wordsFromEngineSegments() {
        val words = Phrases.words("きょうは", "今日は", intArrayOf(3, 4), intArrayOf(2, 1), intArrayOf(0, 1), intArrayOf(0, 1))!!
        assertEquals(listOf(Phrases.Word("きょう", "今日", 0, 0), Phrases.Word("は", "は", 1, 1)), words)
    }

    @Test fun mismatchedSegmentsAreRejected() {
        assertNull(Phrases.words("きょうは", "今日は", intArrayOf(3), intArrayOf(2), IntArray(0), IntArray(0)))
        assertNull(Phrases.words("きょうは", "今日は", IntArray(0), IntArray(0), IntArray(0), IntArray(0)))
    }

    @Test fun unknownPosIsIndependentWord() {
        val words = listOf(Phrases.Word("あ", "亜", -1, -1), Phrases.Word("い", "胃", 99, 99))
        assertEquals(2, Phrases.group(words, cls).size)
    }
}
