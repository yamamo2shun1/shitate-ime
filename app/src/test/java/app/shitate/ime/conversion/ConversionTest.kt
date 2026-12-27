package app.shitate.ime.conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversionTest {
    /**
     * 偽物のエンジン: 文の変換は [sentences] の区切り (無ければ読み全体を 1 文節、表記は [words] の 1 位か読みのまま)、
     * 文節の変換は [words] の候補を返す。呼ばれた文脈を記録する
     */
    private class FakeConverter(
        val sentences: Map<String, List<Phrase>> = emptyMap(),
        val words: Map<String, List<String>> = emptyMap(),
    ) : Conversion.Converter {
        val segmentCalls = ArrayList<Triple<String, String, String>>()

        override fun convertPhrases(left: String, reading: String, right: String, keys: String, spanEnd: IntArray): List<Phrase> =
            sentences[reading] ?: listOf(Phrase(reading, words[reading]?.firstOrNull() ?: reading))

        override fun convertSegment(left: String, reading: String, right: String): List<String> {
            segmentCalls.add(Triple(left, reading, right))
            return words[reading].orEmpty()
        }
    }

    private val kisha = FakeConverter(
        sentences = mapOf(
            "きしゃのきしゃが" to listOf(Phrase("きしゃの", "貴社の"), Phrase("きしゃが", "記者が")),
        ),
        words = mapOf(
            "きしゃの" to listOf("記者の", "貴社の", "汽車の"),
            "きしゃが" to listOf("記者が", "汽車が"),
            "きしゃ" to listOf("記者", "汽車"),
            "のきしゃが" to listOf("の記者が"),
        ),
    )

    @Test fun previewTextMatchesStart() {
        val phrases = kisha.convertPhrases("", "きしゃのきしゃが", "", "", IntArray(0))
        assertEquals("貴社の記者が", Conversion.previewText("きしゃのきしゃが", phrases))
        // 覚えた表記は文節ごとに当てる (変換を始めたときの 1 位と同じ)
        val l = Learning()
        l.record("きしゃが", "汽車が", 1)
        assertEquals("貴社の汽車が", Conversion.previewText("きしゃのきしゃが", phrases, l))
        assertEquals(Conversion.start(kisha, "", "きしゃのきしゃが", "", learning = l).text,
            Conversion.previewText("きしゃのきしゃが", phrases, l))
        // 読み全体がユーザー辞書の語なら、その語
        val d = UserDictionary()
        d.add("きしゃのきしゃが", "キシャノキシャガ", UserDictionary.Pos.NOUN)
        assertEquals("キシャノキシャガ", Conversion.previewText("きしゃのきしゃが", phrases, dictionary = d))
        // エンジンが変換できない・文節が読みと合わない: 読みのまま
        assertEquals("きしゃのきしゃが", Conversion.previewText("きしゃのきしゃが", emptyList()))
        assertEquals("きしゃのきしゃが", Conversion.previewText("きしゃのきしゃが", listOf(Phrase("きしゃ", "記者"))))
    }

    @Test fun learnedTopReplacesFirst() {
        val l = Learning()
        l.record("きしゃが", "汽車が", 1)
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "", learning = l)
        assertEquals("貴社の汽車が", c.text)
        assertEquals("貴社の", c.segments[0].initial)
        assertEquals("汽車が", c.segments[1].initial)
        // 候補を引き直しても、覚えた表記が先頭のまま
        c.focusRight()
        c.loadFocused()
        assertEquals("汽車が", c.focused.candidates[0])
        assertEquals("記者が", c.focused.candidates[1])
    }

    @Test fun userWordForWholeReadingIsSingleSegment() {
        val d = UserDictionary()
        d.add("きしゃのきしゃが", "キシャノキシャガ", UserDictionary.Pos.NOUN)
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "", dictionary = d)
        assertEquals(1, c.segments.size)
        assertEquals("キシャノキシャガ", c.text)
        // 覚えた表記があれば、そちらが 1 位
        val l = Learning()
        l.record("きしゃのきしゃが", "貴社の記者が", 1)
        assertEquals("貴社の記者が", Conversion.start(kisha, "", "きしゃのきしゃが", "", learning = l, dictionary = d).text)
    }

    @Test fun userWordComesBeforeEngineCandidates() {
        val d = UserDictionary()
        d.add("きしゃが", "騎射が", UserDictionary.Pos.NOUN)
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "", dictionary = d)
        // 文の中の文節は、エンジンの 1 位のまま
        assertEquals("貴社の記者が", c.text)
        c.focusRight()
        c.loadFocused()
        assertEquals(listOf("記者が", "騎射が", "汽車が"), c.focused.candidates.take(3))
    }

    @Test fun learnedOrderInResegment() {
        val l = Learning()
        l.record("きしゃ", "汽車", 1)
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "", learning = l)
        c.shrink()   // きしゃ | のきしゃが
        assertEquals("汽車", c.focused.current)
        assertEquals(listOf("汽車", "記者"), c.focused.candidates.take(2))
    }

    @Test fun splitCarriesSegments() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        c.focusRight()
        c.next()
        val s = c.splitAtFocus()
        assertEquals(listOf("貴社の", "汽車が"), s.segments.map { it.current })
        assertEquals(listOf("貴社の", "記者が"), s.segments.map { it.initial })
    }

    @Test fun splitAtFocusCommitsHeadAndKeepsRest() {
        val keys = "kisyanokisyaga"
        val spanEnd = intArrayOf(2, 5, 5, 7, 9, 12, 12, 14)
        val c = Conversion.start(kisha, "前", "きしゃのきしゃが", "後", keys, spanEnd)
        c.focusRight()
        c.next()            // 2 つ目の文節を 汽車が に
        c.focusLeft()
        val s = c.splitAtFocus()
        assertEquals("貴社の", s.committed)
        assertEquals(4, s.readingLength)
        val rest = s.rest!!
        assertEquals("汽車が", rest.text)
        assertEquals(0, rest.focus)
        assertEquals("kisyaga", rest.focusedKeys())
        // 残りの文節を変換し直すときは、確定した文字列が左の文脈に入る
        kisha.segmentCalls.clear()
        rest.shrink()
        assertEquals("前貴社の", kisha.segmentCalls.first().first)
    }

    @Test fun splitAtLastFocusCommitsAll() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        c.focusRight()
        val s = c.splitAtFocus()
        assertEquals("貴社の記者が", s.committed)
        assertEquals(8, s.readingLength)
        assertEquals(null, s.rest)
    }

    @Test fun startSplitsIntoPhrasesAndFocusesFirst() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        assertEquals(listOf("きしゃの", "きしゃが"), c.segments.map { it.reading })
        assertEquals("貴社の記者が", c.text)
        assertEquals(0, c.focus)
        assertEquals(0, c.focusStart)
        assertEquals(3, c.focusEnd)
    }

    @Test fun focusedCandidatesKeepShownOneFirstThenEngineThenKana() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        c.loadFocused()
        assertEquals(listOf("貴社の", "記者の", "汽車の", "きしゃの", "キシャノ"), c.focused.candidates)
        assertEquals("貴社の", c.focused.current)
    }

    @Test fun nextChangesOnlyFocusedSegment() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        c.focusRight()
        c.next()
        assertEquals("汽車が", c.focused.current)
        assertEquals("貴社の汽車が", c.text)
        assertEquals(3, c.focusStart)
        // 文節の候補は左右の文節を文脈にして引く
        assertEquals(Triple("貴社の", "きしゃが", ""), kisha.segmentCalls.last())
    }

    @Test fun focusStopsAtEnds() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        assertFalse(c.focusLeft())
        assertTrue(c.focusRight())
        assertFalse(c.focusRight())
        assertTrue(c.focusLeft())
        assertEquals(0, c.focus)
    }

    @Test fun shrinkMovesLastCharToFollowingAndReconvertsRest() {
        val c = Conversion.start(kisha, "前", "きしゃのきしゃが", "")
        assertTrue(c.shrink())
        assertEquals(listOf("きしゃ", "のきしゃが"), c.segments.map { it.reading })
        assertEquals("記者の記者が", c.text)
        assertEquals(0, c.focus)
        // 縮めた文節は左の文脈と確定済みの右の文で変換する (後ろの読みは渡さない)
        assertEquals(Triple("前", "きしゃ", ""), kisha.segmentCalls.last())
    }

    @Test fun extendTakesFirstCharOfNext() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        c.shrink()
        assertTrue(c.extend())
        assertEquals(listOf("きしゃの", "きしゃが"), c.segments.map { it.reading })
        assertEquals("記者の記者が", c.text)
    }

    @Test fun extendSwallowsWholeNextSegment() {
        val c = Conversion.start(FakeConverter(sentences = mapOf("あい" to listOf(Phrase("あ", "亜"), Phrase("い", "胃")))), "", "あい", "")
        assertTrue(c.extend())
        assertEquals(listOf("あい"), c.segments.map { it.reading })
        assertFalse(c.extend())
    }

    @Test fun shrinkOneCharSegmentDoesNothing() {
        val c = Conversion.start(FakeConverter(), "", "あ", "")
        assertFalse(c.shrink())
        assertEquals(listOf("あ"), c.segments.map { it.reading })
    }

    @Test fun shrinkKeepsChoicesBeforeFocus() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        c.next()   // 1 つ目の文節を 記者の に
        c.focusRight()
        assertTrue(c.shrink())
        assertEquals(listOf("きしゃの", "きしゃ", "が"), c.segments.map { it.reading })
        assertEquals("記者の記者が", c.text)
        assertEquals(1, c.focus)
    }

    @Test fun engineFailureFallsBackToReading() {
        val broken = object : Conversion.Converter {
            override fun convertPhrases(left: String, reading: String, right: String, keys: String, spanEnd: IntArray) = emptyList<Phrase>()
            override fun convertSegment(left: String, reading: String, right: String) = emptyList<String>()
        }
        val c = Conversion.start(broken, "", "てすと", "")
        c.loadFocused()
        assertEquals("てすと", c.text)
        assertEquals(listOf("てすと", "テスト"), c.focused.candidates)
    }

    @Test fun phrasesNotMatchingReadingAreIgnored() {
        val c = Conversion.start(FakeConverter(sentences = mapOf("あい" to listOf(Phrase("あ", "亜")))), "", "あい", "")
        assertEquals(listOf("あい"), c.segments.map { it.reading })
    }

    @Test fun nextAndPrevWrapAround() {
        val c = Conversion.start(FakeConverter(words = mapOf("あ" to listOf("亜"))), "", "あ", "")   // 亜, あ, ア
        c.next(); assertEquals("あ", c.focused.current)
        c.next(); assertEquals("ア", c.focused.current)
        c.next(); assertEquals("亜", c.focused.current)
        c.prev(); assertEquals("ア", c.focused.current)
        c.select(1); assertEquals("あ", c.focused.current)
    }

    @Test fun setFocusedTextAddsAndSelects() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        c.focusRight()
        c.setFocusedText("キシャガ")
        assertEquals("貴社のキシャガ", c.text)
        c.setFocusedText("記者が")   // すでにある候補はそれを選ぶ
        assertEquals("貴社の記者が", c.text)
    }

    @Test fun focusedKeysFollowSegments() {
        // きしゃのきしゃが = kisyanokisyaga (き=ki, しゃ=sya, の=no, き=ki, しゃ=sya, が=ga)
        val keys = "kisyanokisyaga"
        val spanEnd = intArrayOf(2, 5, 5, 7, 9, 12, 12, 14)
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "", keys, spanEnd)
        assertEquals("kisyano", c.focusedKeys())
        c.focusRight()
        assertEquals("kisyaga", c.focusedKeys())
        c.focusLeft()
        c.shrink()   // きしゃ | のきしゃが
        assertEquals("kisya", c.focusedKeys())
    }

    @Test fun focusedKeysUnknownWithoutKeys() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        assertEquals(null, c.focusedKeys())
    }

    @Test fun singleShowsGivenText() {
        val c = Conversion.single(kisha, "", "きしゃ", "", "キシャ", "kisya", intArrayOf(2, 5, 5))
        assertEquals(listOf("きしゃ"), c.segments.map { it.reading })
        c.loadFocused()
        assertEquals("キシャ", c.text)
        assertEquals(listOf("キシャ", "記者", "汽車", "きしゃ"), c.focused.candidates)
        assertEquals("kisya", c.focusedKeys())
    }

    @Test fun candidatesHaveNoDuplicates() {
        assertEquals(listOf("橋", "はし", "箸", "ハシ"), Conversion.buildCandidates("はし", "橋", listOf("はし", "箸", "橋")))
    }

    @Test fun toKatakana() {
        assertEquals("キャッシュ・ヴ", Conversion.toKatakana("きゃっしゅ・ゔ"))
    }

    @Test fun emojiAfterEngineCandidates() {
        val engine = FakeConverter(words = mapOf("おこる" to listOf("怒る", "起こる", "😠")))
        val emoji = EmojiTable.parse("# 表\nおこる\t😠\t😡\t(`Д´)\n")
        val c = Conversion.start(engine, "", "おこる", "", emoji = emoji)
        c.loadFocused()
        // エンジンの候補の後ろに、表にあってエンジンに無いものだけを足す (読みのまま・カタカナは最後)
        assertEquals(listOf("怒る", "起こる", "😠", "😡", "(`Д´)", "おこる", "オコル"), c.focused.candidates)
    }

    /** 小さい数の読みの、数字を一番後ろに回したエンジンの候補 */
    private val ichi = FakeConverter(words = mapOf(
        "いち" to listOf("一", "位置", "市", "イチ", "いち", "壱", "位地", "伊知", "伊地", "依千", "1", "１"),
    ))

    @Test fun digitsAreSixthWithoutLearning() {
        val c = Conversion.start(ichi, "", "いち", "", learning = Learning(), dictionary = UserDictionary())
        c.loadFocused()
        assertEquals(listOf("一", "位置", "市", "イチ", "いち", "1", "１", "壱"), c.focused.candidates.take(8))
    }

    @Test fun learnedSurfacesComeBeforeDigits() {
        val l = Learning()
        for (s in listOf("一路", "壱", "位地", "伊知", "伊地")) l.record("いち", s, 1)
        val c = Conversion.start(ichi, "", "いち", "", learning = l)
        c.loadFocused()
        assertEquals(
            listOf("伊地", "伊知", "位地", "壱", "一路", "一", "位置", "市", "イチ", "いち", "1", "１", "依千"),
            c.focused.candidates.take(13),
        )
    }

    @Test fun userWordComesBeforeDigits() {
        val d = UserDictionary()
        d.add("いち", "壱番", UserDictionary.Pos.NOUN)
        val c = Conversion.start(ichi, "", "いち", "", dictionary = d)
        c.loadFocused()
        assertEquals(listOf("壱番", "一", "位置", "市", "イチ", "いち", "1", "１", "壱"), c.focused.candidates.take(9))
    }

    @Test fun candidatePages() {
        val many = (1..25).map { "候補$it" }
        val c = Conversion.start(FakeConverter(words = mapOf("こうほ" to many)), "", "こうほ", "")
        c.loadFocused()
        val n = c.focused.candidates.size   // 25 + ひらがな + カタカナ = 27
        assertEquals(27, n)
        c.nextPage(); assertEquals(10, c.focused.index)
        c.next(); c.next(); c.nextPage(); assertEquals(20, c.focused.index)
        c.nextPage(); assertEquals(26, c.focused.index)   // 最後の組: 最後の候補
        c.nextPage(); assertEquals(0, c.focused.index)    // 最後の候補の次は最初
        c.prevPage(); assertEquals(20, c.focused.index)   // 最初の前は最後の組の頭
        c.next(); c.next(); c.prevPage(); assertEquals(20, c.focused.index)   // 組の途中ならその組の頭
        c.prevPage(); assertEquals(10, c.focused.index)
    }

    // ---- 頭の語の学習 ----

    private val gakushu = FakeConverter(
        sentences = mapOf(
            "がくしゅうについて" to listOf(Phrase("がくしゅうについて", "学修について").withHead(5, 2)),
            "がくしゅうを" to listOf(Phrase("がくしゅうを", "学修を").withHead(5, 2)),
            "きがする" to listOf(Phrase("きが", "気が").withHead(1, 1), Phrase("する", "する")),
        ),
        words = mapOf(
            "がくしゅうについて" to listOf("学修について", "学習について"),
            "きが" to listOf("気が", "木が"),
        ),
    )

    @Test fun headWordIsLearnedAndUsedWithOtherParticles() {
        val l = Learning()
        val c = Conversion.start(gakushu, "", "がくしゅうについて", "", learning = l)
        c.next()   // 学習について を選ぶ
        assertEquals("学習について", c.text)
        val records = Conversion.learningRecords(c.segments, c.boundaryChanges(), l)
        assertEquals(listOf("がくしゅうについて" to "学習について", "がくしゅう" to "学習"), records)
        records.forEach { (r, s) -> l.record(r, s, 1) }
        // 付属語が違う文節でも、頭の語の覚えた表記にエンジンの付属語をつけて 1 位にする
        val c2 = Conversion.start(gakushu, "", "がくしゅうを", "", learning = l)
        assertEquals("学習を", c2.text)
        // 入力中の文全体の候補も同じ
        assertEquals("学習を", Conversion.previewText("がくしゅうを", gakushu.convertPhrases("", "がくしゅうを", ""), l))
        // そのまま確定すると、頭の語の覚えた中身を新しくする (文節の読みは覚えていないので覚えない)
        assertEquals(listOf("がくしゅう" to "学習"), Conversion.learningRecords(c2.segments, c2.boundaryChanges(), l))
    }

    @Test fun oneCharHeadWordIsNotLearned() {
        val l = Learning()
        val c = Conversion.start(gakushu, "", "きがする", "", learning = l)
        c.next()   // 木が
        assertEquals(listOf("きが" to "木が"), Conversion.learningRecords(c.segments, c.boundaryChanges(), l))
    }

    private val koron = FakeConverter(
        sentences = mapOf("ころんで" to listOf(Phrase("ころんで", "転んで").withHead(3, 2))),
        words = mapOf(
            "ころん" to listOf("コロン", "転ん", "："),
            "ころんで" to listOf("転んで", "ころんで"),
        ),
    )

    /** 確定したときと同じように覚える */
    private fun commit(c: Conversion, l: Learning, day: Int = 1) =
        Conversion.learningRecords(c.segments, c.boundaryChanges(), l).forEach { (r, s) -> l.record(r, s, day) }

    /** 「ころん」を [surface] に選び直して確定する */
    private fun chooseForKoron(surface: String, l: Learning) {
        val c = Conversion.start(koron, "", "ころん", "", learning = l)
        c.loadFocused()
        c.select(c.focused.candidates.indexOf(surface))
        assertEquals(surface, c.text)
        commit(c, l)
    }

    @Test fun chosenSymbolIsLearned() {
        val l = Learning()
        assertEquals("コロン", Conversion.start(koron, "", "ころん", "", learning = l).text)
        chooseForKoron("：", l)
        // 次の変換の 1 位と、入力中の文全体の候補
        assertEquals("：", Conversion.start(koron, "", "ころん", "", learning = l).text)
        assertEquals("：", Conversion.previewText("ころん", koron.convertPhrases("", "ころん", ""), l))
    }

    @Test fun learnedSymbolIsNotUsedForHeadWord() {
        val l = Learning()
        chooseForKoron("：", l)
        val c = Conversion.start(koron, "", "ころんで", "", learning = l)
        assertEquals("転んで", c.text)
        assertEquals("転んで", Conversion.previewText("ころんで", koron.convertPhrases("", "ころんで", ""), l))
        // エンジンの 1 位のまま確定しても、「ころん」の 1 位は替わらない
        commit(c, l, 2)
        assertEquals(listOf("："), l.surfaces("ころん"))
        assertFalse(l.contains("ころんで"))
    }

    @Test fun wordBehindLearnedSymbolIsUsedForHeadWord() {
        val l = Learning()
        l.record("ころん", "コロン", 1)
        l.record("ころん", "：", 2)
        assertEquals("コロンで", Conversion.start(koron, "", "ころんで", "", learning = l).text)
        assertEquals("：", Conversion.start(koron, "", "ころん", "", learning = l).text)
    }

    @Test fun forgetLearnedSymbol() {
        val l = Learning()
        chooseForKoron("：", l)
        val c = Conversion.start(koron, "", "ころん", "", learning = l)
        c.loadFocused()
        assertTrue(c.isLearned(0))
        assertTrue(c.forget(0))
        assertEquals("コロン", c.text)
        assertEquals("コロン", Conversion.start(koron, "", "ころん", "", learning = l).text)
    }

    @Test fun engineTopIsNotLearned() {
        val l = Learning()
        val c = Conversion.start(gakushu, "", "がくしゅうについて", "", learning = l)
        assertEquals(emptyList<Pair<String, String>>(), Conversion.learningRecords(c.segments, c.boundaryChanges(), l))
    }

    // ---- 文節の区切りの学習 ----

    private val haisha = FakeConverter(
        sentences = mapOf(
            "きょうはいしゃにいく" to listOf(Phrase("きょうはい", "今日はい"), Phrase("しゃにいく", "社に行く")),
            "いしゃにいく" to listOf(Phrase("いしゃに", "医者に"), Phrase("いく", "行く")),
        ),
        words = mapOf(
            "きょうは" to listOf("今日は"),
            "いしゃに" to listOf("医者に"),
            "いく" to listOf("行く"),
            "きょうはい" to listOf("今日はい"),
        ),
    )

    @Test fun changedBoundariesAreLearnedAndApplied() {
        val l = Learning()
        val c = Conversion.start(haisha, "", "きょうはいしゃにいく", "", learning = l)
        assertEquals(listOf("きょうはい", "しゃにいく"), c.segments.map { it.reading })
        c.shrink()   // きょうは | いしゃに | いく
        assertEquals("今日は医者に行く", c.text)
        val changes = c.boundaryChanges()
        assertEquals(listOf("きょうはいしゃにいく" to "きょうは|いしゃに|いく"), changes)
        Conversion.learningRecords(c.segments, changes, l).forEach { (r, s) -> l.record(r, s, 1) }
        // 次は、覚えた区切りで変換する
        val c2 = Conversion.start(haisha, "", "きょうはいしゃにいく", "", learning = l)
        assertEquals(listOf("きょうは", "いしゃに", "いく"), c2.segments.map { it.reading })
        assertEquals("今日は医者に行く", c2.text)
        // 覚えた区切りのまま確定しても、区切りは変えていないので覚え直さない
        assertEquals(emptyList<Pair<String, String>>(), c2.boundaryChanges())
        // 入力中の文全体の候補も、覚えた区切りで作る
        val phrases = Conversion.phrasesFor(haisha, "", "きょうはいしゃにいく", "", learning = l)
        assertEquals("今日は医者に行く", Conversion.previewText("きょうはいしゃにいく", phrases, l))
        // 学習を使わなければ、エンジンの区切りのまま
        assertEquals(listOf("きょうはい", "しゃにいく"), Conversion.start(haisha, "", "きょうはいしゃにいく", "").segments.map { it.reading })
    }

    @Test fun boundaryChangesAreSplitAtSharedBoundaries() {
        // 始め: あい|うえ|おか|きく  いま: あ|いうえ|おか|き|く
        val reading = "あいうえおかきく"
        val before = setOf(2, 4, 6)
        val after = setOf(1, 4, 6, 7)
        assertEquals(
            listOf("あいうえ" to "あ|いうえ", "きく" to "き|く"),
            Conversion.boundaryChanges(reading, before, after, reading.length),
        )
        // 確定する分 (頭から 4 字) にかかる範囲だけ
        assertEquals(listOf("あいうえ" to "あ|いうえ"), Conversion.boundaryChanges(reading, before, after, 4))
        assertEquals(emptyList<Pair<String, String>>(), Conversion.boundaryChanges(reading, before, before, reading.length))
    }

    @Test fun splitAtFocusCarriesBoundaryChanges() {
        val c = Conversion.start(haisha, "", "きょうはいしゃにいく", "")
        c.shrink()   // きょうは | いしゃに | いく
        val s = c.splitAtFocus()
        assertEquals(listOf("きょうはいしゃにいく" to "きょうは|いしゃに|いく"), s.boundaries)
        // 残りは、いまの区切りを始めの区切りとして続ける
        assertEquals(emptyList<Pair<String, String>>(), s.rest!!.boundaryChanges())
    }

    // ---- 覚えた候補を忘れる ----

    @Test fun forgetLearnedCandidateReordersTheSegment() {
        val l = Learning()
        l.record("きしゃが", "汽車が", 1)
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "", learning = l)
        c.focusRight()
        c.loadFocused()
        assertEquals(listOf("汽車が", "記者が", "きしゃが", "キシャガ"), c.focused.candidates)
        assertTrue(c.isLearned(0))
        assertFalse(c.isLearned(1))   // エンジンの候補は忘れられない
        assertFalse(c.forget(1))
        assertTrue(c.forget(0))
        // エンジンの順に戻る。選んでいた候補を忘れたので 1 位を選ぶ
        assertEquals(listOf("記者が", "汽車が", "きしゃが", "キシャガ"), c.focused.candidates)
        assertEquals("貴社の記者が", c.text)
        assertFalse(l.contains("きしゃが"))
        assertFalse(c.isLearned(1))
    }

    @Test fun forgetKeepsTheChosenCandidate() {
        val l = Learning()
        l.record("きしゃが", "汽車が", 1)
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "", learning = l)
        c.focusRight()
        c.next()   // 記者が を選ぶ
        assertEquals("記者が", c.focused.current)
        assertTrue(c.forget(0))
        assertEquals("記者が", c.focused.current)
    }

    @Test fun forgetHeadWordLearnedCandidate() {
        val engine = FakeConverter(
            sentences = mapOf("がくしゅうを" to listOf(Phrase("がくしゅうを", "学修を").withHead(5, 2))),
            words = mapOf("がくしゅうを" to listOf("学修を", "学習を")),
        )
        val l = Learning()
        l.record("がくしゅう", "学習", 1)
        val c = Conversion.start(engine, "", "がくしゅうを", "", learning = l)
        assertEquals("学習を", c.text)   // 頭の語の覚えた表記 + 付属語
        assertTrue(c.isLearned(0))
        assertTrue(c.forget(0))
        assertFalse(l.contains("がくしゅう"))
        assertEquals("学修を", c.text)
    }

    @Test fun forgetDoesNothingWithoutLearning() {
        val c = Conversion.start(kisha, "", "きしゃのきしゃが", "")
        assertFalse(c.isLearned(0))
        assertFalse(c.forget(0))
    }

    // ---- AI 学習 ----

    private val making = FakeConverter(
        sentences = mapOf(
            "ぶひんをさくせいする" to listOf(Phrase("ぶひんを", "部品を").withHead(3, 2), Phrase("さくせいする", "作成する").withHead(4, 2)),
            "さくせいする" to listOf(Phrase("さくせいする", "作成する").withHead(4, 2)),
        ),
        words = mapOf(
            "ぶひんを" to listOf("部品を"), "ぶひん" to listOf("部品"), "ぶひんをさ" to listOf("部品をさ"),
            "さくせいする" to listOf("作成する", "作製する"), "さくせい" to listOf("作成", "作製", "："),
            "をさくせいする" to listOf("を作成する"), "くせいする" to listOf("癖する"),
        ),
    )

    private fun Conversion.ai(changed: Boolean = boundaryChanges().isNotEmpty()) = Conversion.aiRecord(segments, changed)

    /** エンジンの 1 位のままなら学ばず、選び直したら文全体を学ぶ */
    @Test fun aiLearnsOnlyWhatDiffersFromTheEngine() {
        val c = Conversion.start(making, "", "ぶひんをさくせいする", "", ai = true)
        assertEquals(null, c.ai())
        c.focusRight()
        c.select(1)
        assertEquals("ぶひんをさくせいする" to "部品を作製する", c.ai())
    }

    /** エンジンが「作成」、覚えた表記で画面が「作製」のとき: そのままなら学び、「作成」に戻したら学ばない */
    @Test fun aiComparesWithTheEngineNotTheScreen() {
        val l = Learning()
        l.record("さくせいする", "作製する", 1)
        fun start() = Conversion.start(making, "", "ぶひんをさくせいする", "", learning = l, ai = true)
        val c = start()
        assertEquals("部品を作製する", c.text)
        assertEquals("作製する", c.segments[1].initial)
        assertEquals("部品を作製する", c.ai()!!.second)
        c.focusRight()
        c.select(c.also { it.loadFocused() }.focused.candidates.indexOf("作成する"))
        assertEquals("部品を作成する", c.text)
        assertEquals(null, c.ai())
        // 今の学習の記録は、画面に出した 1 位と比べたまま
        assertTrue("さくせいする" to "作成する" in Conversion.learningRecords(c.segments, c.boundaryChanges(), l))

        // 文節までの確定: 確定する文節だけを比べ、残りはエンジンの 1 位を持ち続ける
        val split = start().splitAtFocus()
        assertEquals("部品を", split.committed)
        assertEquals(null, Conversion.aiRecord(split.segments, split.boundaries.isNotEmpty()))
        val rest = split.rest!!
        assertEquals("さくせいする" to "作製する", rest.ai())
        rest.select(rest.also { it.loadFocused() }.focused.candidates.indexOf("作成する"))
        assertEquals(null, rest.ai())
    }

    /** 使い分けている表記は、エンジンの 1 位を優先する (変換・頭の語・予測の先頭)。オフなら最後に選んだもの */
    @Test fun aiPrefersEngineTopAmongLearned() {
        val phrases = making.convertPhrases("", "ぶひんをさくせいする", "", "", IntArray(0))
        for (reading in listOf("さくせいする" to "する", "さくせい" to "")) {
            val l = Learning()
            l.record(reading.first, "作製" + reading.second, 1)
            assertEquals("1 つだけなら覚えた表記", "部品を作製する", Conversion.previewText("ぶひんをさくせいする", phrases, l, ai = true))
            l.record(reading.first, "作成" + reading.second, 2)
            l.record(reading.first, "作製" + reading.second, 3)
            for ((ai, want) in listOf(true to "部品を作成する", false to "部品を作製する")) {
                assertEquals(want, Conversion.previewText("ぶひんをさくせいする", phrases, l, ai = ai))
                assertEquals(want, Conversion.start(making, "", "ぶひんをさくせいする", "", learning = l, ai = ai).text)
            }
        }
    }

    @Test fun aiAfterResegmenting() {
        val l = Learning()
        l.record("さくせい", "作製", 1)
        val c = Conversion.start(making, "", "さくせいする", "", learning = l, ai = true)
        c.shrink(); c.shrink()
        // 区切り直した文節のエンジンの 1 位は、並べ替える前の候補の 1 番目
        assertEquals("作製", c.segments[0].current)
        assertEquals("作成", c.segments[0].engine)
        // 区切りを変えたら、表記がエンジンの 1 位のままでも学ぶ
        val d = Conversion.start(making, "", "ぶひんをさくせいする", "", ai = true)
        d.extend()
        assertEquals("ぶひんをさ" to "部品をさ", d.segments[0].reading to d.segments[0].engine)
        assertEquals(null, d.ai(changed = false))
    }

    /** エンジンの 1 位から作っていない文節と、学ばない表記が混ざった確定では学ばない */
    @Test fun aiSkipsWhatTheEngineDidNotChoose() {
        val dict = UserDictionary()
        dict.add("さくせいする", "サクセイする", UserDictionary.Pos.NOUN)
        val word = Conversion.start(making, "", "さくせいする", "", dictionary = dict, ai = true)
        word.next()
        assertEquals(null, word.ai())
        assertEquals(null, Conversion.single(making, "", "さくせいする", "", "サクセイスル", ai = true).ai())
        // 変換できずに読みのままにした文節 (選び直しても学ばない)
        val none = Conversion.start(FakeConverter(sentences = mapOf("さくせい" to emptyList()), words = making.words), "", "さくせい", "", ai = true)
        assertEquals("さくせい", none.text)
        assertEquals(null, none.segments[0].engine)
        none.next()
        assertEquals(null, none.ai())
        // エンジンが読みと同じ表記を 1 位に選んだときは、選び直しを学ぶ
        val kana = Conversion.start(FakeConverter(sentences = mapOf("さくせい" to listOf(Phrase("さくせい", "さくせい"))), words = making.words), "", "さくせい", "", ai = true)
        assertEquals("さくせい", kana.segments[0].engine)
        assertEquals("読みのままなら学ばない", null, kana.ai(changed = true))
        kana.next()
        assertEquals("さくせい" to "作成", kana.ai())
        // 記号だけの表記
        kana.select(kana.focused.candidates.indexOf("："))
        assertEquals("：", kana.text)
        assertEquals(null, kana.ai())
    }

    /** 数字を全角にする設定: 全角になっただけでは学ばず、選び直しはエンジンが変換した半角の形で学ぶ */
    @Test fun aiLearnsHalfWidthDigits() {
        val inner = FakeConverter(
            sentences = mapOf("3かいさくせい" to listOf(Phrase("3かい", "3回"), Phrase("さくせい", "作成"))),
            words = mapOf("3かい" to listOf("3回", "3階"), "さくせい" to listOf("作成", "作製")),
        )
        val c = Conversion.start(FullWidthNumberConverter(inner), "", "３かいさくせい", "", ai = true)
        assertEquals("３回作成", c.text)
        assertEquals(null, c.ai())
        c.focusRight()
        c.select(1)
        assertEquals("３回作製", c.text)
        assertEquals("3かいさくせい" to "3回作製", c.ai())
    }
}
