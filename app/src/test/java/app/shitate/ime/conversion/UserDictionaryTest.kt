package app.shitate.ime.conversion

import app.shitate.ime.conversion.UserDictionary.Pos
import app.shitate.ime.conversion.UserDictionary.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserDictionaryTest {

    @Test fun addNormalizesReading() {
        val d = UserDictionary()
        assertNull(d.add(" シュンティ ", " shunti ", Pos.NOUN))
        assertEquals(listOf(UserDictionary.Entry("しゅんてぃ", "shunti", Pos.NOUN)), d.entries)
        assertEquals(listOf("shunti"), d.lookup("しゅんてぃ"))
    }

    @Test fun addRejectsBadEntries() {
        val d = UserDictionary()
        assertEquals(Problem.EMPTY, d.add("", "語", Pos.NOUN))
        assertEquals(Problem.EMPTY, d.add("よみ", " ", Pos.NOUN))
        assertEquals(Problem.READING_NOT_HIRAGANA, d.add("yomi", "読み", Pos.NOUN))
        assertEquals(Problem.READING_NOT_HIRAGANA, d.add("よみ1", "読み", Pos.NOUN))
        assertEquals(Problem.CONTROL_CHAR, d.add("よみ", "読\tみ", Pos.NOUN))
        assertEquals(Problem.TOO_LONG, d.add("あ".repeat(UserDictionary.MAX_READING + 1), "語", Pos.NOUN))
        assertEquals(Problem.GODAN_FORM, d.add("ぐぐった", "ググった", Pos.GODAN))
        assertEquals(Problem.GODAN_FORM, d.add("ぐぐる", "ググル", Pos.GODAN))
        assertEquals(Problem.ICHIDAN_FORM, d.add("たべ", "食べ", Pos.ICHIDAN))
        assertEquals(Problem.ADJECTIVE_FORM, d.add("えもく", "エモく", Pos.ADJECTIVE))
        assertEquals(0, d.size)
        assertNull(d.add("ー", "ー", Pos.NOUN))
        assertEquals(Problem.DUPLICATE, d.add("ー", "ー", Pos.PERSON))
    }

    @Test fun replaceKeepsPositionAndChecksDuplicates() {
        val d = UserDictionary()
        d.add("あ", "A", Pos.NOUN)
        d.add("い", "I", Pos.NOUN)
        d.add("う", "U", Pos.NOUN)
        val old = d.entries[1]
        assertEquals(Problem.DUPLICATE, d.replace(old, "あ", "A", Pos.PLACE))
        assertNull(d.replace(old, "いい", "II", Pos.PLACE))
        assertEquals(listOf("A", "II", "U"), d.entries.map { it.word })
        assertEquals(Pos.PLACE, d.entries[1].pos)
        // 同じ語の品詞だけを替えるのはよい
        assertNull(d.replace(d.entries[1], "いい", "II", Pos.PERSON))
    }

    @Test fun completionsByShortestReading() {
        val d = UserDictionary()
        d.add("しゅんてぃあいえむいー", "shunti IME", Pos.NOUN)
        d.add("しゅんてぃ", "shunti", Pos.NOUN)
        d.add("しゅん", "旬", Pos.NOUN)
        d.add("しか", "鹿", Pos.NOUN)
        assertEquals(listOf("旬", "shunti", "shunti IME"), d.completions("しゅん", 5))
        assertEquals(listOf("shunti"), d.completions("しゅんて", 1))
        assertTrue(d.completions("", 5).isEmpty())
    }

    @Test fun nounFormsUseTemplate() {
        val d = UserDictionary()
        d.add("しゅんてぃ", "shunti", Pos.NOUN)
        d.add("たなか", "田仲", Pos.PERSON)
        d.add("いけぶくろ", "池袋", Pos.PLACE)
        assertEquals(
            listOf(
                UserDictionary.Form("しゅんてぃ", "shunti", "ねこ", "猫"),
                UserDictionary.Form("たなか", "田仲", "やまだ", "山田"),
                UserDictionary.Form("いけぶくろ", "池袋", "とうきょう", "東京"),
            ),
            d.forms(),
        )
    }

    @Test fun verbAndAdjectiveFormsAreInflected() {
        val d = UserDictionary()
        d.add("ぐぐる", "ググる", Pos.GODAN)
        val godan = d.forms()
        assertEquals(6, godan.size)
        assertTrue(UserDictionary.Form("ぐぐっ", "ググっ", "はしっ", "走っ") in godan)
        assertTrue(UserDictionary.Form("ぐぐれ", "ググれ", "はしれ", "走れ") in godan)

        d.clear()
        d.add("ばえる", "映える", Pos.ICHIDAN)
        assertEquals(
            listOf("ばえ", "ばえる", "ばえれ", "ばえろ", "ばえよ"),
            d.forms().map { it.reading },
        )
        assertEquals("食べろ", d.forms()[3].tmplSurface)

        d.clear()
        d.add("えもい", "エモい", Pos.ADJECTIVE)
        assertTrue(UserDictionary.Form("えもかっ", "エモかっ", "たかかっ", "高かっ") in d.forms())
    }

    @Test fun serializeAndParse() {
        val d = UserDictionary()
        d.add("しゅんてぃ", "shunti", Pos.NOUN)
        d.add("ぐぐる", "ググる", Pos.GODAN)
        d.add("たべる", "食べる", Pos.ICHIDAN)
        val p = UserDictionary.parse(d.serialize())
        assertEquals(d.entries, p.dictionary.entries)
        assertTrue(p.errors.isEmpty())
        assertEquals(0, p.duplicates)
    }

    @Test fun parseSkipsBadLinesAndDuplicates() {
        val text = "\uFEFF# コメント\n" +
            "\n" +
            "かな\t仮名\n" +              // 品詞の省略は名詞
            "やまだ\t山田\t人名\n" +
            "ぐぐる\tググる\tgodan\n" +   // 英字の名前も読む
            "たべる\t食べる\t動詞(一段)\n" + // 空白の有無は問わない
            "かな\t仮名\t名詞\n" +         // 重なり
            "よみだけ\n" +                 // 列が足りない
            "あ\tA\t副詞\n" +              // 知らない品詞
            "abc\tABC\n"                   // 読みがひらがなでない
        val p = UserDictionary.parse(text)
        assertEquals(
            listOf(Pos.NOUN, Pos.PERSON, Pos.GODAN, Pos.ICHIDAN),
            p.dictionary.entries.map { it.pos },
        )
        assertEquals(1, p.duplicates)
        assertEquals(listOf("8: よみだけ", "9: あ\tA\t副詞", "10: abc\tABC"), p.errors)
    }

    @Test fun mergeAddsOnlyNewEntries() {
        val a = UserDictionary()
        a.add("あ", "A", Pos.NOUN)
        val b = UserDictionary()
        b.add("あ", "A", Pos.PERSON)
        b.add("い", "I", Pos.NOUN)
        assertEquals(1, a.merge(b))
        assertEquals(listOf("A", "I"), a.entries.map { it.word })
        assertEquals(Pos.NOUN, a.entries[0].pos)
    }
}
