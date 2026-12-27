package app.shitate.ime.conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 組み立てた語を集める処理。入力欄の文を [text] に持ち、確定とキーに合わせて変える (カーソルは [cursor]) */
class UnknownWordsTest {
    private val words = UnknownWords()
    private var version = 1
    private var text = ""
    private var cursor = 0

    /** 判定に回った語の表記 */
    private val found = ArrayList<UnknownWords.Word>()
    private fun surfaces() = found.map { it.surface }

    private val before get() = text.substring(0, cursor).takeLast(UnknownWords.WINDOW)
    private val after get() = text.substring(cursor)

    private fun insert(s: String) {
        text = text.substring(0, cursor) + s + text.substring(cursor)
        cursor += s.length
    }

    /** 文節: 「読み/表記」か、付属語の付いた「頭の読み/頭の表記+付属語」 */
    private fun segment(s: String): Conversion.Segment {
        val (reading, surface) = s.split('/')
        val tail = surface.substringAfter('+', "")
        return Conversion.Segment(reading + tail, surface.replace("+", ""), reading.length, tail)
    }

    /** 変換して確定する */
    private fun commit(vararg segments: String, done: Boolean = true) {
        val segs = segments.map { segment(it) }
        found += words.commit(before, after, segs, version, done)
        if (done) insert(segs.joinToString("") { it.current })
    }

    /** 変換しないで入れる */
    private fun plain(s: String) {
        words.plain(s, true)
        insert(s)
    }

    /** ⌫ を [n] 回アプリに渡す */
    private fun delete(n: Int) {
        words.unsure()
        text = text.removeRange(cursor - n, cursor)
        cursor -= n
    }

    private fun enter() {
        found += words.enter(before, version)
        insert("\n")
    }

    private fun leave(active: Boolean = false) {
        found += words.leave(active, version)
        assertTrue(words.isEmpty)
        text = ""
        cursor = 0
    }

    private fun assertFound(vararg expected: String) {
        assertEquals(expected.toList(), surfaces())
        found.clear()
    }

    @Test fun joinsPiecesCommittedOneByOne() {
        commit("きら/煌")
        commit("ぼし/星")
        commit("がくえん/学園")
        assertFound()
        leave()
        assertEquals(listOf("きらぼしがくえん"), found.map { it.reading })
        assertEquals(listOf("煌", "星", "学園"), found[0].parts.map { it.surface })
        assertFound("煌星学園")
    }

    @Test fun joinsPiecesOfOneConversion() {
        commit("きら/煌", "ぼし/星", "がくえん/学園+に")
        assertFound()
        // 次の確定で、残っていると確かめてから返す
        commit("いく/行く")
        assertFound("煌星学園")
        leave()
        assertFound()
    }

    @Test fun joinsAcrossConversions() {
        commit("きょう/今日+は", "きら/煌")
        commit("ぼし/星", "がくえん/学園+で", "はく/珀")
        commit("おうりゅう/桜龍+と")
        leave()
        assertFound("煌星学園", "珀桜龍")
    }

    @Test fun breaksAtKanaAndSymbols() {
        for (gap in listOf("と", "、", "\n", " ", "A", "1", "・")) {
            commit("きら/煌")
            plain(gap)
            commit("ぼし/星")
            leave()
            assertFound()
            commit("きら/煌", "ぼし/星")
            plain(gap)
            commit("がくえん/学園")
            leave()
            assertFound("煌星")
        }
        // 記号も変換で確定する
        commit("きら/煌", "ぼし/星", "。/。")
        commit("がくえん/学園")
        leave()
        assertFound("煌星")
    }

    /** IME を通らずに入った文字 (アプリに渡したキー) も、次の確定で切れ目になる */
    @Test fun breaksAtTextTypedThroughTheApp() {
        commit("きら/煌", "ぼし/星")
        words.unsure()
        insert(" ")
        commit("がくえん/学園")
        leave()
        assertFound("煌星")
        commit("きら/煌", "ぼし/星")
        words.unsure()
        insert("組")
        commit("がくえん/学園+に")
        leave()
        assertFound()
    }

    @Test fun ignoresPartsOfLongerWords() {
        // 前から漢字が続いている
        insert("私立")
        commit("きら/煌", "ぼし/星")
        leave()
        assertFound()
        // 後ろに漢字が続いている
        insert("高校")
        cursor = 0
        commit("きら/煌", "ぼし/星")
        leave()
        assertFound()
        insert("高校")
        cursor = 0
        commit("きら/煌", "ぼし/星")
        enter()
        leave()
        assertFound()
        // 読みの分からない予測の語が隣にある
        commit("きら/煌", "ぼし/星")
        plain("学園")
        leave()
        plain("私立")
        commit("きら/煌", "ぼし/星")
        leave()
        assertFound()
        // 分けられない文節 (選び直して、付属語が合わなくなったなど) が続く
        commit("きら/煌", "ぼし/星", "たべる/食べる")
        leave()
        assertFound()
        // ひらがなが間にあれば覚える
        insert("私の")
        commit("きら/煌", "ぼし/星")
        leave()
        assertFound("煌星")
    }

    @Test fun limitsTheNumberAndTheLength() {
        commit("がくえん/学園")
        leave()
        assertFound()
        val many = Array(9) { "き/木" }
        commit(*many.copyOf(8).requireNoNulls())
        leave()
        assertFound("木".repeat(8))
        commit(*many)
        leave()
        assertFound()
        commit(*many)
        commit("と/と")
        commit("きら/煌", "ぼし/星")
        leave()
        assertFound("煌星")
        // 読み 16 字・表記 12 字まで
        commit("あいうえおかきく/亜", "あいうえおかきく/胃")
        leave()
        assertFound("亜胃")
        commit("あいうえおかきく/亜", "あいうえおかきくけ/胃")
        leave()
        assertFound()
        commit("あ/アイウエオカ", "い/アイウエオカ")
        leave()
        assertFound("アイウエオカアイウエオカ")
        commit("あ/アイウエオカ", "い/アイウエオカキ")
        leave()
        assertFound()
    }

    @Test fun countsRareKanji() {
        // 拡張漢字 (2 つの char で 1 字) と、互換漢字の「﨑」
        commit("つち/𠮷", "さき/﨑", "の/々", "かー/カー")
        leave()
        assertFound("𠮷﨑々カー")
        assertEquals(1, UnknownWords.length("𠮷"))
        insert("𠮷")
        commit("きら/煌", "ぼし/星")
        leave()
        assertFound()
        commit("きら/煌", "ぼし/星", "はんかく/ﾊﾝｶｸ")
        leave()
        assertFound("煌星")
    }

    @Test fun replacedEndingUsesTheNewPiece() {
        commit("きら/煌")
        commit("ほし/干")
        delete(1)
        commit("ぼし/星")
        leave()
        assertEquals("きらぼし", found.single().reading)
        assertFound("煌星")
    }

    @Test fun discardsWhatNoLongerMatches() {
        // 断片の途中の字だけを消した
        commit("きら/煌", "ぼし/星", "がくえん/学園")
        delete(1)
        commit("いん/院")
        leave()
        assertFound()
        // カーソルを動かした
        insert("前の文です")
        commit("きら/煌", "ぼし/星")
        words.unsure()
        cursor = 2
        commit("がくえん/学園")
        leave()
        assertFound()
        // 全部を消して打ち直した
        commit("きら/煌", "ぼし/星")
        delete(2)
        commit("しろ/白", "ほし/星")
        leave()
        assertFound("白星")
    }

    @Test fun failedCommitsAreNotCollected() {
        commit("きら/煌", "ぼし/星", done = false)
        leave()
        assertFound()
        // 前の分は残るが、確かめられるまでは数えない
        commit("きら/煌", "ぼし/星")
        commit("がくえん/学園", done = false)
        leave()
        assertFound()
        commit("きら/煌", "ぼし/星")
        commit("がくえん/学園", done = false)
        commit("がくえん/学園")
        leave()
        assertFound("煌星学園")
        commit("きら/煌", "ぼし/星")
        words.plain("と", false)
        leave()
        assertFound()
    }

    @Test fun enterCountsOnlyWhatIsLeft() {
        commit("きら/煌", "ぼし/星")
        enter()
        assertFound("煌星")
        leave()
        assertFound()
        // 末尾を消してすぐ Enter
        commit("きら/煌", "がくえん/学園")
        delete(1)
        enter()
        assertFound()
        leave()
        // 余計に打った字だけを消した
        commit("きら/煌", "ぼし/星")
        insert("a")
        delete(1)
        enter()
        assertFound("煌星")
        leave()
        // 終わりの断片を丸ごと消したら、残った分
        commit("きら/煌", "ぼし/星", "がくえん/学園")
        delete(2)
        enter()
        assertFound("煌星")
        // 40 字より長く続けて確定しても、照らし合わせられる
        leave()
        commit("あ/" + "あ".repeat(60), "きら/煌", "ぼし/星")
        enter()
        assertFound("煌星")
    }

    @Test fun keysAndUndoNeedConfirmation() {
        commit("きら/煌", "ぼし/星")
        words.unsure()
        leave()
        assertFound()
        // 確定を取り消して、確定し直さずに離れる・Enter を渡す
        for (end in listOf({ leave() }, { enter() })) {
            text = ""
            cursor = 0
            commit("きら/煌", "ぼし/星")
            delete(2)
            end()
            assertFound()
            words.clear()
        }
        text = ""
        cursor = 0
        // 取り消して別の語にする
        commit("きら/煌")
        commit("ぼし/干")
        delete(1)
        commit("ぼし/星")
        leave()
        assertFound("煌星")
        // 変換中・入力中のまま離れた
        commit("きら/煌", "ぼし/星")
        leave(active = true)
        assertFound()
    }

    @Test fun bracketsLeaveTheCursorInside() {
        for (inside in listOf(true, false)) {
            commit("きら/煌", "ぼし/星")
            commit("かっこ/「」")
            if (inside) cursor--
            commit("がくえん/学園", "ちょう/長")
            leave()
            assertFound("煌星", "学園長")
        }
        commit("きら/煌", "ぼし/星")
        plain("「」")
        cursor--
        enter()
        assertFound("煌星")
    }

    @Test fun changedVersionDiscards() {
        val ends = listOf({ leave() }, { enter() }, { commit("と/と"); leave() })
        for (end in ends) {
            text = ""
            cursor = 0
            commit("きら/煌", "ぼし/星")
            version++
            end()
            assertFound()
        }
        commit("きら/煌", "ぼし/星")
        leave()
        assertEquals(version, found.single().version)
        assertFound("煌星")
    }

    @Test fun splitsOnlyWhenTheParticleStillMatches() {
        fun split(s: Conversion.Segment) = UnknownWords.split(listOf(s))
        val s = Conversion.Segment("じょうほうを", "情報を", 5, "を")
        assertEquals(listOf(UnknownWords.Piece("じょうほう", "情報"), UnknownWords.Piece(null, "を")), split(s))
        s.candidates = listOf("情報", "上方を")
        assertEquals("付属語が合わない", listOf(UnknownWords.Piece("じょうほうを", "情報")), split(s))
        s.index = 1
        assertEquals("上方", split(s)[0].surface)
        assertEquals(listOf(UnknownWords.Piece(null, "食べる")), split(Conversion.Segment("たべる", "食べる")))
        assertEquals("読みにひらがなでない字", listOf(UnknownWords.Piece(null, "２０円")), split(Conversion.Segment("20えん", "２０円")))
    }
}
