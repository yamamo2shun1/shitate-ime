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

    @Test fun pendingWordsAreNotOffered() {
        val l = Learning()
        assertTrue(l.isEmpty)
        l.addPending("きらぼしがくえん", "煌星学園", 1)
        assertFalse(l.isEmpty)
        assertEquals("覚えた読みの数には入れない", 0, l.size)
        assertTrue(l.isPending("きらぼしがくえん", "煌星学園"))
        assertFalse(l.has("きらぼしがくえん", "煌星学園"))
        assertFalse(l.contains("きらぼしがくえん"))
        assertNull(l.top("きらぼしがくえん"))
        assertEquals(emptyList<String>(), l.completions("きらぼし", 5))
        assertFalse(l.hasCompletion("き", "煌星学園"))
        assertTrue(l.removePending("きらぼしがくえん", "煌星学園"))
        assertFalse(l.removePending("きらぼしがくえん", "煌星学園"))
        assertTrue(l.isEmpty)
    }

    @Test fun pendingWordsKeepOrderAndDropTheOldest() {
        val l = Learning()
        for (i in 0 until Learning.MAX_PENDING) l.addPending("よみ", "語$i", 1)
        // 数え直したものは、いちばん後に回る
        l.addPending("よみ", "語0", 2)
        l.addPending("よみ", "新", 2)
        val expected = (2 until Learning.MAX_PENDING).map { "よみ" to "語$it" } + ("よみ" to "語0") + ("よみ" to "新")
        assertEquals(expected, l.pendingWords())
        assertEquals(expected, Learning.parse(l.serialize()).pendingWords())
        // 上限より多く書いてあれば、前に数えたものから捨てる
        val more = l.serialize() + "new:よみ\t1\t3\t後\n"
        assertEquals(expected.drop(1) + ("よみ" to "後"), Learning.parse(more).pendingWords())
        l.clear()
        assertTrue(l.isEmpty)
    }

    /** 通常の学習と数えかけの語は、どちらが満杯でも押し出し合わない */
    @Test fun pendingWordsAndLearningNeverPushEachOtherOut() {
        val l = Learning(maxReadings = 2)
        l.record("か", "蚊", 1)
        l.record("き", "木", 1)
        for (i in 0 until Learning.MAX_PENDING) l.addPending("よみ", "語$i", 1)
        for (r in listOf(l, Learning.parse(l.serialize(), maxReadings = 2))) {
            assertEquals(listOf("蚊", "木"), listOf("か", "き").map { r.top(it) })
            assertEquals(Learning.MAX_PENDING, r.pendingWords().size)
        }
        l.record("く", "句", 2)
        for (r in listOf(l, Learning.parse(l.serialize(), maxReadings = 2))) {
            assertEquals("通常の学習どうしの追い出しは、これまでどおり", 2, r.size)
            assertEquals("句", r.top("く"))
            assertEquals(Learning.MAX_PENDING, r.pendingWords().size)
        }
    }

    private fun derived(l: Learning, words: List<UserDictionary.Entry>, keep: List<UserDictionary.Entry> = emptyList()) =
        l.derivedFrom(words.map { it.reading to it.word }.toSet(), UserDictionary.surfacesOf(keep)).map { it.second }.toSet()

    @Test fun derivedFromFindsTheWordAndItsParticles() {
        val l = Learning()
        val r = "きらぼしがくえん"
        for ((reading, surface) in listOf(r to "きら星学園", r to "煌星学園", r + "に" to "煌星学園に", r + "には" to "煌星学園には",
            r + "ぶ" to "煌星学園部", r + "を" to "きら星学園を", "きらぼし" to "煌星", "がくえん" to "学園", "|" + r to "きら|ぼし|がくえん")) l.record(reading, surface, 1)
        val word = UserDictionary.Entry(r, "煌星学園")
        assertEquals(setOf("煌星学園", "煌星学園に", "煌星学園には"), derived(l, listOf(word)))
        // ほかの登録語と、それに付属語の付いた形は残す
        assertEquals(setOf("煌星学園"), derived(l, listOf(word), listOf(UserDictionary.Entry(r + "に", "煌星学園に"))))
        // 消す語より短い登録語は、守る理由にならない
        assertEquals(setOf("煌星学園", "煌星学園に", "煌星学園には"), derived(l, listOf(word), listOf(UserDictionary.Entry("きらぼし", "煌星"))))
    }

    @Test fun derivedFromKeepsInflectedForms() {
        val l = Learning()
        for ((reading, surface) in listOf("ぐぐ" to "愚愚", "ぐぐった" to "愚愚った", "ぐぐれば" to "愚愚れば", "ぐぐを" to "愚愚を", "ぐぐい" to "愚愚い", "ぐぐくて" to "愚愚くて")) l.record(reading, surface, 1)
        val word = UserDictionary.Entry("ぐぐ", "愚愚")
        assertEquals(6, derived(l, listOf(word)).size)
        assertEquals(setOf("愚愚", "愚愚を", "愚愚い", "愚愚くて"), derived(l, listOf(word), listOf(UserDictionary.Entry("ぐぐる", "愚愚る", UserDictionary.Pos.GODAN))))
        assertEquals(setOf("愚愚", "愚愚を", "愚愚った", "愚愚れば"), derived(l, listOf(word), listOf(UserDictionary.Entry("ぐぐい", "愚愚い", UserDictionary.Pos.ADJECTIVE))))
    }
}
