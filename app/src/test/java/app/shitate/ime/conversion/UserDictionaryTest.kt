package app.shitate.ime.conversion

import app.shitate.ime.conversion.UserDictionary.Entry
import app.shitate.ime.conversion.UserDictionary.Merged
import app.shitate.ime.conversion.UserDictionary.PackProblem
import app.shitate.ime.conversion.UserDictionary.Pos
import app.shitate.ime.conversion.UserDictionary.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun parseStopsAtTheWordLimit() {
        val rows = (0..UserDictionary.MAX_ENTRIES).map { "あ\tA$it\t名詞" }
        val p = UserDictionary.parse((rows + rows.first()).joinToString("\n"))
        assertEquals(UserDictionary.MAX_ENTRIES, p.dictionary.size)
        assertEquals(listOf("${rows.size}: ${rows.last()}"), p.errors)
        assertEquals("上限の後でも、重なりは重なりと数える", 1, p.duplicates)
    }

    @Test fun mergeAddsOnlyNewEntries() {
        val a = UserDictionary()
        a.add("あ", "A", Pos.NOUN)
        val b = UserDictionary()
        b.add("あ", "A", Pos.PERSON)
        b.add("い", "I", Pos.NOUN)
        assertEquals(Merged(added = 1, packed = 0, packs = 0, refusedPacks = 0), a.merge(b))
        assertEquals(listOf("A", "I"), a.entries.map { it.word })
        assertEquals(Pos.NOUN, a.entries[0].pos)
    }

    // ---- パック ----

    /** パックは 仕事・空・趣味 の順に作り、語は 趣味 → 無し → 仕事 の順に登録した辞書 */
    private fun packed() = UserDictionary().apply {
        for (p in listOf("仕事", "空", "趣味")) assertNull(addPack(p))
        assertNull(add("きゃんぷ", "キャンプ", Pos.NOUN, "趣味"))
        assertNull(add("たなか", "田仲", Pos.PERSON))
        assertNull(add("ぐぐる", "ググる", Pos.GODAN, "仕事"))
    }

    private fun assertSame(expected: UserDictionary, actual: UserDictionary) {
        assertEquals(expected.packs, actual.packs)
        assertEquals(expected.entries, actual.entries)
    }

    private fun roundTrip(d: UserDictionary): UserDictionary {
        val p = UserDictionary.parse(d.serialize())
        assertTrue(p.errors.isEmpty() && p.packErrors.isEmpty())
        assertEquals(0, p.duplicates)
        return p.dictionary
    }

    /** 語の行と、それ以外の行 */
    private fun rows(d: UserDictionary) = d.serialize().lines().filter { it.isNotEmpty() }.partition { !it.startsWith("#") }

    /** 前の版の上限 (1,000,000 バイト) をまたぐ例: 10,000 語 */
    private fun large(pack: String) = UserDictionary().apply {
        val source = buildString {
            if (pack.isNotEmpty()) append("#pack\t$pack\n")
            repeat(UserDictionary.MAX_ENTRIES) {
                append("あ\t${"漢".repeat(10)}${"%04d".format(it)}\t名詞")
                if (pack.isNotEmpty()) append('\t').append(pack)
                append('\n')
            }
        }
        resetTo(UserDictionary.parse(source).dictionary)
    }

    private fun bytes(d: UserDictionary) = d.serialize().toByteArray().size

    @Test fun packsSurviveSerializeAndMergeIntoEmpty() {
        val empty = UserDictionary().apply { addPack("い"); addPack("あ") }
        for (d in listOf(packed(), empty)) {
            assertSame(d, roundTrip(d))
            // 実際の取り込みと同じ道
            val into = UserDictionary()
            assertEquals(Merged(d.size, 0, d.packs.size, 0), into.merge(roundTrip(d)))
            assertSame(d, into)
        }
        assertFalse(empty.isEmpty)
        assertEquals(0, empty.size)
        assertTrue(UserDictionary().isEmpty)
    }

    @Test fun packedFileStaysReadableAsThreeColumns() {
        val (words, others) = rows(packed())
        assertEquals(listOf("きゃんぷ\tキャンプ\t名詞\t趣味", "たなか\t田仲\t人名", "ぐぐる\tググる\t動詞 (五段)\t仕事"), words)
        assertTrue(others.all { it.startsWith("#") })
        val plain = UserDictionary().apply { for (e in packed().entries) add(e.reading, e.word, e.pos) }
        assertEquals(rows(plain).first, words.map { it.split('\t').take(3).joinToString("\t") })
    }

    @Test fun fourthColumnIsIgnoredWithoutPackLines() {
        val p = UserDictionary.parse("かな\t仮名\t名詞\tコメント\nやまだ\t山田\t人名\n")
        assertTrue(p.dictionary.packs.isEmpty())
        assertEquals(listOf("", ""), p.dictionary.entries.map { it.pack })
        assertTrue(p.errors.isEmpty() && p.packErrors.isEmpty())
    }

    @Test fun parseKeepsWordsWhateverThePackColumnSays() {
        val long = "長".repeat(UserDictionary.MAX_PACK + 1)
        val p = UserDictionary.parse(
            "かな\t仮名\t名詞\t 仕事 \n" +     // パックの行が後ろにある
                "やまだ\t山田\t\t書いていない\n" + // パックの行に無い名前 (品詞は省略)
                "たなか\t田仲\t人名\t$long\n" +  // 長すぎる名前
                "すずき\t鈴木\t人名\t\n" +
                "#pack\t趣味\t\t\r\n" +          // 表計算のソフトが足した空の列
                "#pack\t仕事\n" +
                "#pack\t仕事\n" +
                "#pack\t\n",
        )
        assertEquals(listOf("趣味", "仕事", "書いていない"), p.dictionary.packs)
        assertEquals(listOf("仮名" to "仕事", "山田" to "書いていない", "田仲" to "", "鈴木" to ""), p.dictionary.entries.map { it.word to it.pack })
        assertTrue(p.errors.isEmpty())
        assertEquals(listOf("8: #pack\t", "3: たなか\t田仲\t人名\t$long"), p.packErrors)
    }

    @Test fun parseKeepsWordsBeyondThePackLimit() {
        val p = UserDictionary.parse(buildString {
            for (i in 0..UserDictionary.MAX_PACKS) append("#pack\tP$i\n")
            append("あ\tA\t名詞\tP0\nい\tI\t名詞\tP${UserDictionary.MAX_PACKS}\n")
        })
        assertEquals(UserDictionary.MAX_PACKS, p.dictionary.packs.size)
        assertEquals(listOf("P0", ""), p.dictionary.entries.map { it.pack })
        assertEquals(2, p.packErrors.size)
    }

    @Test fun packNamesAreChecked() {
        val d = UserDictionary()
        assertNull(d.addPack(" 仕事　"))
        assertEquals(listOf("仕事"), d.packs)
        assertEquals(PackProblem.DUPLICATE, d.addPack("仕事"))
        assertEquals(PackProblem.EMPTY, d.addPack(" 　"))
        assertEquals(PackProblem.CONTROL_CHAR, d.addPack("仕\t事"))
        assertEquals(PackProblem.CONTROL_CHAR, d.addPack("仕\n事"))
        assertEquals(PackProblem.TOO_LONG, d.addPack("長".repeat(UserDictionary.MAX_PACK + 1)))
        assertNull(d.addPack("長".repeat(UserDictionary.MAX_PACK)))
        for (i in d.packs.size until UserDictionary.MAX_PACKS) assertNull(d.addPack("P$i"))
        assertEquals(PackProblem.FULL, d.addPack("もう 1 つ"))
        // 無いパックには入れない
        assertNull(d.add("あ", "A", Pos.NOUN, "無い"))
        assertEquals("", d.entries[0].pack)
    }

    @Test fun packOperationsKeepWordOrder() {
        val d = UserDictionary()
        d.addPack("甲"); d.addPack("乙")
        d.add("かな", "仮名", Pos.NOUN, "甲")
        d.add("かな", "加奈", Pos.PERSON, "乙")
        d.add("かな", "佳奈", Pos.PERSON)
        val forms = d.forms()
        fun assertOrder() {
            assertEquals(listOf("仮名", "加奈", "佳奈"), d.lookup("かな"))
            assertEquals(listOf("仮名", "加奈", "佳奈"), d.completions("か", 5))
            assertEquals(forms, d.forms())
        }

        assertEquals(PackProblem.DUPLICATE, d.renamePack("甲", "乙"))
        assertEquals(PackProblem.EMPTY, d.renamePack("甲", " "))
        assertNull(d.renamePack("甲", "甲"))
        assertNull(d.renamePack("甲", "丙"))
        assertEquals(listOf("丙", "乙"), d.packs)
        assertEquals(listOf("丙", "乙", ""), d.entries.map { it.pack })
        assertOrder()

        assertEquals(0, d.move(d.entries, "無い"))
        assertEquals(2, d.move(d.entries, "丙"))
        assertEquals(listOf("丙", "丙", "丙"), d.entries.map { it.pack })
        // 古い一覧の語 (パックが違う) でも、読みと単語で見つける
        assertEquals(1, d.move(listOf(Entry("かな", "加奈", Pos.PERSON, "乙")), ""))
        assertEquals(listOf("丙", "", "丙"), d.entries.map { it.pack })
        assertOrder()

        assertTrue(d.removePack("乙", withWords = true).isEmpty())
        assertTrue(d.removePack("無い", withWords = true).isEmpty())
        d.move(d.entries.take(1), "")
        d.addPack("丁")
        d.move(d.entries.take(1), "丁")
        assertTrue(d.removePack("丁", withWords = false).isEmpty())
        assertOrder()
        assertEquals(listOf("佳奈"), d.removePack("丙", withWords = true).map { it.word })
        assertEquals(listOf("仮名", "加奈"), d.lookup("かな"))
        assertTrue(d.packs.isEmpty())
    }

    @Test fun replaceKeepsOrChangesPack() {
        val d = packed()
        assertNull(d.replace(d.entries[0], "きゃんぷ", "camp", Pos.NOUN))
        assertEquals("趣味", d.entries[0].pack)
        assertNull(d.replace(d.entries[0], "きゃんぷ", "camp", Pos.NOUN, ""))
        assertEquals("", d.entries[0].pack)
        // 重なりは、パックが違っても見る
        assertEquals(Problem.DUPLICATE, d.add("ぐぐる", "ググる", Pos.GODAN, "趣味"))
    }

    @Test fun mergeFillsOnlyWordsWithoutPack() {
        val d = UserDictionary()
        d.addPack("自分")
        d.add("あ", "A", Pos.NOUN)
        d.add("い", "I", Pos.NOUN, "自分")
        d.add("う", "U", Pos.NOUN)
        val other = UserDictionary()
        other.addPack("空"); other.addPack("仕事")
        other.add("い", "I", Pos.NOUN, "仕事")
        other.add("え", "E", Pos.NOUN, "仕事")
        other.add("あ", "A", Pos.PLACE, "仕事")
        other.add("う", "U", Pos.NOUN)
        assertEquals(Merged(added = 1, packed = 1, packs = 2, refusedPacks = 0), d.merge(other))
        assertEquals(listOf("自分", "空", "仕事"), d.packs)
        assertEquals(
            listOf(Entry("あ", "A", Pos.NOUN, "仕事"), Entry("い", "I", Pos.NOUN, "自分"), Entry("う", "U"), Entry("え", "E", Pos.NOUN, "仕事")),
            d.entries,
        )
        assertFalse(d.merge(other).changed)
    }

    @Test fun mergeCanAddOnlyPacks() {
        val d = UserDictionary()
        val m = d.merge(UserDictionary().apply { addPack("空") })
        assertEquals(Merged(added = 0, packed = 0, packs = 1, refusedPacks = 0), m)
        assertTrue(m.changed)
    }

    @Test fun mergeAtPackLimitKeepsWords() {
        val d = UserDictionary()
        for (i in 0 until UserDictionary.MAX_PACKS) d.addPack("P$i")
        assertEquals(Merged(added = 3, packed = 0, packs = 0, refusedPacks = 3), d.merge(packed()))
        assertEquals(listOf("", "", ""), d.entries.map { it.pack })
    }

    @Test fun mergeAtWordLimitStillFillsPacks() {
        val d = large("")
        val last = d.entries.last()
        val other = UserDictionary()
        other.addPack("仕事")
        other.add("い", "I", Pos.NOUN, "仕事")
        other.add(last.reading, last.word, last.pos, "仕事")
        assertEquals(Merged(added = 0, packed = 1, packs = 1, refusedPacks = 0), d.merge(other))
        assertEquals(UserDictionary.MAX_ENTRIES, d.size)
        assertEquals("仕事", d.entries.last().pack)
    }

    @Test fun addMissingLeavesRegisteredWords() {
        val d = packed()
        val before = d.entries
        assertEquals(0, d.addMissing(listOf(Entry("タナカ", "田仲"), Entry("abc", "だめ")), "未知語"))
        assertEquals(before, d.entries)
        assertFalse("足す語が無ければパックを作らない", "未知語" in d.packs)

        val words = listOf(Entry("ぐぐる", "ググる"), Entry("シタテ", " 仕立 "), Entry("したて", "仕立"))
        assertEquals(1, d.addMissing(words, "未知語"))
        assertEquals(before + Entry("したて", "仕立", Pos.NOUN, "未知語", auto = true), d.entries)
        assertEquals("未知語", d.packs.last())

        for (i in d.packs.size until UserDictionary.MAX_PACKS) d.addPack("P$i")
        val size = d.size
        assertEquals("パックを作れなければ語も足さない", 0, d.addMissing(listOf(Entry("べつ", "別")), "新しい"))
        assertEquals(size, d.size)
        val none = UserDictionary()
        for (name in listOf("", " 　", "長".repeat(UserDictionary.MAX_PACK + 1))) {
            assertEquals("使えない名前なら足さない", 0, none.addMissing(listOf(Entry("べつ", "別")), name))
        }
        assertTrue(none.isEmpty)
        assertEquals(0, large("").addMissing(listOf(Entry("い", "I")), "未知語"))
    }

    @Test fun largestFileFitsTheLimit() {
        val pack = "長".repeat(UserDictionary.MAX_PACK)
        val source = buildString {
            for (i in 0 until UserDictionary.MAX_PACKS - 1) append("#pack\t${"空".repeat(UserDictionary.MAX_PACK - 1)}${'一' + i}\n")
            append("#pack\t$pack\n")
            repeat(UserDictionary.MAX_ENTRIES) {
                val word = "漢".repeat(UserDictionary.MAX_WORD - 3) + ('一' + it / 100) + ('一' + it % 100) + "る"
                append("${"あ".repeat(UserDictionary.MAX_READING - 1)}る\t$word\t動詞 (五段)\t$pack\n")
            }
        }
        val d = UserDictionary.parse(source).dictionary
        assertEquals(UserDictionary.MAX_ENTRIES, d.size)
        assertEquals(UserDictionary.MAX_PACKS, d.packs.size)
        assertTrue("${bytes(d)}", bytes(d) in 3_600_000..UserDictionary.MAX_FILE_BYTES)
    }

    @Test fun packNamesCanCrossTheOldImportLimit() {
        assertTrue(bytes(large("")) <= 1_000_000)
        val d = large("仕".repeat(UserDictionary.MAX_PACK))
        assertTrue("${bytes(d)}", bytes(d) in 1_000_001..UserDictionary.MAX_FILE_BYTES)
        assertSame(d, roundTrip(d))
    }

    /** 「未知語」パックに、手で登録した「手動」と自動で登録した「自動語」がある辞書 */
    private fun mixed() = UserDictionary().apply {
        assertNull(addPack(UserDictionary.UNKNOWN_PACK))
        assertNull(addPack("仕事"))
        assertNull(add("しゅどう", "手動", Pos.NOUN, UserDictionary.UNKNOWN_PACK))
        assertEquals(1, addMissing(listOf(Entry("しゅどう", "手動"), Entry("じどうご", "自動語")), UserDictionary.UNKNOWN_PACK))
    }

    private fun autoWords(d: UserDictionary) = d.entries.filter { it.auto }.map { it.word }
    private fun auto(d: UserDictionary) = d.entries.first { it.word == "自動語" }

    @Test fun onlyWordsAddedAutomaticallyAreMarked() {
        val d = mixed()
        assertEquals(listOf("自動語"), autoWords(d))
        assertEquals(listOf("自動語"), autoWords(roundTrip(d)))
        assertSame(d, roundTrip(d))
        // 画面からの書き出しには入らず、取り込んだ語にも付かない
        val exported = UserDictionary.parse(d.serialize(marks = false)).dictionary
        assertEquals(emptyList<String>(), autoWords(exported))
        assertTrue(d.serialize(marks = false).lines().filter { !it.startsWith("#") && it.isNotEmpty() }.all { it.split('\t').size == 4 })
        val merged = UserDictionary()
        merged.merge(d)
        assertEquals(2, merged.size)
        assertEquals(emptyList<String>(), autoWords(merged))
        // 登録済みの自動の語は、取り込んでもそのまま
        d.merge(exported)
        assertEquals(listOf("自動語"), autoWords(d))
    }

    @Test fun marksAreReadOnlyForTheUnknownWordPack() {
        val d = UserDictionary.parse("#pack\t未知語\n#pack\t仕事\nあ\t亜\t名詞\t仕事\t自動\nい\t胃\t名詞\t未知語\tメモ\nう\t鵜\t名詞\t未知語\t自動\nえ\t絵\t名詞\t\t自動\n").dictionary
        assertEquals(listOf("鵜"), autoWords(d))
        assertEquals(emptyList<String>(), autoWords(UserDictionary.parse("う\t鵜\t名詞\t未知語\t自動\n").dictionary))
    }

    @Test fun touchedWordsLoseTheMark() {
        val pack = UserDictionary.UNKNOWN_PACK
        val changes = listOf<(UserDictionary) -> Unit>(
            { it.move(listOf(auto(it)), "仕事"); it.move(listOf(auto(it)), pack) },
            { it.renamePack(pack, "別"); it.renamePack("別", pack) },
            { it.removePack(pack, withWords = false); it.addPack(pack); it.move(it.entries, pack) },
            { assertNull(it.replace(auto(it), "じどうごう", "自動語", Pos.NOUN)); assertNull(it.replace(auto(it), "じどうご", "自動語", Pos.NOUN)) },
            { assertNull(it.replace(auto(it), "じどうご", "自動語", Pos.PERSON)) },
            { assertNull(it.replace(auto(it), "じどうご", "自動語", Pos.NOUN, "仕事")) },
            { it.remove(auto(it)); assertNull(it.add("じどうご", "自動語", Pos.NOUN, pack)) },
        )
        changes.forEachIndexed { i, change ->
            val d = mixed()
            change(d)
            assertEquals("$i", emptyList<String>(), autoWords(roundTrip(d)))
            assertTrue("$i", d.contains(Entry("じどうご", "自動語")))
        }
        // 何も変えずに登録を押した・同じパックへ移しただけなら残る
        val d = mixed()
        assertNull(d.replace(auto(d), "ジドウゴ", " 自動語 ", Pos.NOUN))
        d.move(d.entries, pack)
        assertEquals(listOf("自動語"), autoWords(d))
    }
}
