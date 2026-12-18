package app.shitate.ime.romaji

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RomajiComposerTest {
    // 単体テストの作業フォルダはモジュール (app/) の直下
    private val table = RomajiTable.parse(File("src/main/assets/romaji_default.tsv").readText())

    private fun type(keys: String, t: RomajiTable = table): RomajiComposer =
        RomajiComposer(t).also { c -> keys.forEach { c.input(it) } }

    private fun commit(keys: String, t: RomajiTable = table): String = type(keys, t).commit()

    @Test fun dropKanaKeepsKeysInStep() {
        val c = type("kisyanokisyaga")
        c.dropKana(4)   // きしゃの を除く
        assertEquals("きしゃが", c.kana)
        assertEquals("kisyaga", c.keys)
        assertArrayEquals(intArrayOf(2, 5, 5, 7), c.spanEnd)
        // 残りを全部除くと空
        c.dropKana(4)
        assertTrue(c.isEmpty)
        assertEquals("", c.keys)
    }

    @Test fun dropKanaIgnoredWithPending() {
        val c = type("kak")
        c.dropKana(1)
        assertEquals("か", c.kana)
        assertEquals("k", c.pending)
    }

    @Test fun basic() {
        assertEquals("きょうはいいてんきですね", commit("kyouhaiitenkidesune"))
        assertEquals("しゃしん", commit("shashin"))
        assertEquals("ちゃんと", commit("chanto"))
        assertEquals("つくえ", commit("tukue"))
        assertEquals("つくえ", commit("tsukue"))
    }

    @Test fun n() {
        // n + 子音・n の重ね・n' ・末尾の n
        assertEquals("かんじ", commit("kanji"))
        assertEquals("こんにちは", commit("konnnitiha"))
        assertEquals("きんえん", commit("kin'en"))
        assertEquals("ほん", commit("hon"))
        // nn のあとの母音は「ん + 母音」(Google 日本語入力と同じ)
        assertEquals("んあ", commit("nna"))
        // n の直後の y は拗音
        assertEquals("にゃ", commit("nya"))
    }

    @Test fun sokuon() {
        assertEquals("がっこう", commit("gakkou"))
        assertEquals("まっちゃ", commit("matcha"))
        assertEquals("っ", commit("xtu"))
    }

    @Test fun pendingIsShownUntilResolved() {
        val c = type("ky")
        assertEquals("", c.kana)
        assertEquals("ky", c.pending)
        assertEquals("ky", c.display)
        c.input('a')
        assertEquals("きゃ", c.display)
    }

    @Test fun unknownKeysStayAsTyped() {
        assertEquals("q", commit("q"))   // q は qa などの途中なので確定時にそのまま
        assertEquals("1", commit("1"))
        assertEquals("ー、。「」", commit("-,.[]"))
    }

    @Test fun uppercaseIsLowered() {
        assertEquals("か", commit("KA"))
    }

    @Test fun backspace() {
        val c = type("kyou")
        c.backspace()
        assertEquals("きょ", c.display)
        c.input('k')
        c.backspace()
        assertEquals("きょ", c.display)
        c.backspace()
        c.backspace()
        assertTrue(c.isEmpty)
        c.backspace()   // 空で消しても落ちない
        assertTrue(c.isEmpty)
    }

    @Test fun keySpans() {
        // かなの i 文字目がキーの何文字目までで決まったか (変換エンジンの kkc_set_keys に渡すもの)
        val c = type("kyouha")
        assertEquals("kyouha", c.keys)
        assertEquals("きょうは", c.kana)
        assertArrayEquals(intArrayOf(3, 3, 4, 6), c.spanEnd)
        // 促音: 「っ」は 1 つ目の k で決まり、2 つ目の k は次のかなに回る
        val s = type("kka")
        assertEquals("っか", s.kana)
        assertArrayEquals(intArrayOf(1, 3), s.spanEnd)
    }

    @Test fun customTableOverridesDefault() {
        // 例: c + 母音を か行 にする
        val custom = table.overriddenBy(RomajiTable.parse("ci\tき\nce\tけ\n"))
        assertEquals("かきくけこ", commit("cacicuceco", custom))
        // 上書きしていない項目はそのまま
        assertEquals("しゃしん", commit("shashin", custom))
    }

    @Test fun parseSkipsCommentsAndBrokenLines() {
        val t = RomajiTable.parse("# comment\n\nka\tか\nbroken\nloop\t\tloop\n")
        assertEquals(1, t.size)
        assertEquals("か", t.exact("ka")?.output)
    }

    @Test fun saveAndRestore() {
        val c = type("kisyak")
        val s = c.save()
        c.clear()
        c.restore(s)
        assertEquals("きしゃ", c.kana)
        assertEquals("k", c.pending)
        assertEquals("kisyak", c.keys)
        assertArrayEquals(intArrayOf(2, 5, 5), c.spanEnd)
        // 控えは後から打っても変わらない
        c.input('a')
        assertEquals("きしゃ", s.kana)
    }

    @Test fun setKanaHasNoKeys() {
        val c = type("abc")
        c.setKana("きしゃ")
        assertEquals("きしゃ", c.kana)
        assertEquals("", c.keys)
        assertEquals(3, c.spanEnd.size)
        c.backspace()
        assertEquals("きし", c.kana)
    }

    @Test fun inputKanaAndChangeLast() {
        val c = RomajiComposer(RomajiTable.parse(File("src/main/assets/romaji_default.tsv").readText()))
        c.input('k')
        c.inputKana("は")   // 打ちかけの k は先にかなにしきる
        assertEquals("kは", c.kana)
        assertTrue(c.changeLast { KanaVariants.cycle(it) })
        assertEquals("kば", c.kana)
        assertEquals("kば", c.keys)
        c.backspace()
        assertEquals("k", c.kana)
        assertFalse(c.changeLast { KanaVariants.cycle(it) })   // 変えられない字
        c.clear()
        assertFalse(c.changeLast { KanaVariants.cycle(it) })   // かなが無い
    }
}
