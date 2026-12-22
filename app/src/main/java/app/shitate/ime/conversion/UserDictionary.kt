package app.shitate.ime.conversion

/**
 * ユーザー辞書: 読み (ひらがな) → 単語と品詞。
 *
 * - 登録した語は変換エンジンの辞書の語と同じく変換の網に入り、モデルが文脈で採点する ([forms])。
 *   品詞は、エンジンの辞書にある同じ品詞の代表語 (猫・山田・東京・書く・食べる・高い など) から品詞 ID とコストを写して決める。
 *   動詞と形容詞は、代表語の活用形と同じ語尾の形も作って入れる (ぐぐる/ググる → ググった・ググれば)
 * - 読みがちょうど一致したときは候補の前に出し ([lookup])、入力中は読みの頭が合えば予測にも出す ([completions])
 * - ファイルの形は TSV (読み <TAB> 単語 <TAB> 品詞) ([serialize] / [parse])
 *
 * 品詞の代表語と活用の語尾の表は、shunti IME の Android 版
 * (https://github.com/shuntilettuce/Japanese-IME-for-HarmonyOS-next の android/app/src/main/java/com/shunti/japaneseime/UserDict.kt、
 * MIT License、Copyright (c) 2026 shuntilettuce) から取った。
 *
 * Android に依存しない (単体テストできる)。
 */
class UserDictionary {

    /** 品詞。[label] はファイルと画面に出す名前 */
    enum class Pos(val key: String, val label: String) {
        NOUN("noun", "名詞"),
        PERSON("person", "人名"),
        PLACE("place", "地名"),
        GODAN("godan", "動詞 (五段)"),
        ICHIDAN("ichidan", "動詞 (一段)"),
        ADJECTIVE("adjective", "形容詞");

        companion object {
            /** 名前 ([label]、空白は無視) か [key] から。分からなければ null */
            fun of(s: String): Pos? {
                val t = s.replace(" ", "").replace("　", "")
                return entries.firstOrNull { it.label.replace(" ", "") == t || it.key.equals(t, ignoreCase = true) }
            }
        }
    }

    data class Entry(val reading: String, val word: String, val pos: Pos = Pos.NOUN)

    /** 変換の網に入れる形: 読み・表記と、品詞を写す代表語の同じ形 */
    data class Form(val reading: String, val surface: String, val tmplReading: String, val tmplSurface: String)

    /** 登録できない理由 */
    enum class Problem {
        /** 読みか単語が空 */
        EMPTY,
        /** 読みにひらがな (と ー) 以外の字がある */
        READING_NOT_HIRAGANA,
        /** タブ・改行を含む */
        CONTROL_CHAR,
        /** 読みか単語が長すぎる */
        TOO_LONG,
        /** 五段の動詞の終わりが合わない (読みと単語の最後が同じ「う く ぐ す つ ぬ ぶ む る」) */
        GODAN_FORM,
        /** 一段の動詞が「る」で終わらない */
        ICHIDAN_FORM,
        /** 形容詞が「い」で終わらない */
        ADJECTIVE_FORM,
        /** 同じ読みと単語がもうある */
        DUPLICATE,
        /** 語の数が上限 */
        FULL,
    }

    private val list = ArrayList<Entry>()

    val entries: List<Entry> get() = list.toList()
    val size: Int get() = list.size

    /** 登録する。読みはひらがなにそろえる (カタカナで入れてもよい)。できなければ理由 */
    fun add(reading: String, word: String, pos: Pos): Problem? {
        val e = Entry(normalizeReading(reading), word.trim(), pos)
        check(e)?.let { return it }
        if (contains(e)) return Problem.DUPLICATE
        if (list.size >= MAX_ENTRIES) return Problem.FULL
        list.add(e)
        return null
    }

    /** [old] を差し替える (並びの位置はそのまま)。できなければ理由 (そのときは何も変えない) */
    fun replace(old: Entry, reading: String, word: String, pos: Pos): Problem? {
        val i = list.indexOf(old)
        if (i < 0) return add(reading, word, pos)
        val e = Entry(normalizeReading(reading), word.trim(), pos)
        check(e)?.let { return it }
        if (list.withIndex().any { (j, x) -> j != i && x.reading == e.reading && x.word == e.word }) return Problem.DUPLICATE
        list[i] = e
        return null
    }

    fun remove(e: Entry) {
        list.remove(e)
    }

    fun clear() {
        list.clear()
    }

    /** 中身を [other] と同じにする (このオブジェクトを持っているところからも、そう見える) */
    fun resetTo(other: UserDictionary) {
        list.clear()
        list.addAll(other.list)
    }

    /** 同じ読みと単語があるか (品詞は問わない) */
    fun contains(e: Entry): Boolean = list.any { it.reading == e.reading && it.word == e.word }

    /** 読みがちょうど [reading] の単語 (登録した順) */
    fun lookup(reading: String): List<String> =
        if (reading.isEmpty()) emptyList() else list.filter { it.reading == reading }.map { it.word }.distinct()

    /** 読みが [prefix] で始まる単語 (読みの短い順・登録した順)。予測に使う */
    fun completions(prefix: String, max: Int): List<String> {
        if (prefix.isEmpty() || max <= 0) return emptyList()
        return list.withIndex()
            .filter { it.value.reading.startsWith(prefix) }
            .sortedWith(compareBy({ it.value.reading.length }, { it.index }))
            .map { it.value.word }
            .distinct()
            .take(max)
    }

    /** [other] の語のうち、まだ無いものを足す。足した数 */
    fun merge(other: UserDictionary): Int {
        var n = 0
        for (e in other.list) {
            if (list.size >= MAX_ENTRIES) break
            if (!contains(e)) {
                list.add(e)
                n++
            }
        }
        return n
    }

    /** 変換の網に入れる形の一覧 */
    fun forms(): List<Form> = list.flatMap { forms(it) }

    fun serialize(): String = buildString {
        append(HEADER)
        for (e in list) append(e.reading).append('\t').append(e.word).append('\t').append(e.pos.label).append('\n')
    }

    /** [parse] の結果: 読めた辞書と、読めない行 (「行番号: 中身」) と、重なって飛ばした行の数 */
    class Parsed(val dictionary: UserDictionary, val errors: List<String>, val duplicates: Int)

    companion object {
        /** 語の数の上限と、読み・単語の長さの上限 */
        const val MAX_ENTRIES = 10_000
        const val MAX_READING = 32
        const val MAX_WORD = 64

        private const val HEADER =
            "# Shitate IME のユーザー辞書\n" +
                "# 1 行 1 語: 読み <TAB> 単語 <TAB> 品詞。# で始まる行と空行は読み飛ばす。\n" +
                "#   品詞: 名詞 / 人名 / 地名 / 動詞 (五段) / 動詞 (一段) / 形容詞 (省略すると名詞)\n" +
                "#   動詞と形容詞は終止形で書く (例: ぐぐる<TAB>ググる<TAB>動詞 (五段))\n"

        /** 読みの字: ひらがな (ぁ〜ゖ) と長音 */
        private fun isReadingChar(c: Char) = c in 'ぁ'..'ゖ' || c == 'ー'

        /** 前後の空白を除き、カタカナ (ァ〜ヶ) をひらがなにする */
        fun normalizeReading(s: String): String = buildString {
            for (c in s.trim()) append(if (c in 'ァ'..'ヶ') c - 0x60 else c)
        }

        /** 登録できる形か (重なりは見ない) */
        fun check(e: Entry): Problem? {
            val r = e.reading
            val w = e.word
            return when {
                r.isEmpty() || w.isEmpty() -> Problem.EMPTY
                (r + w).any { it == '\t' || it == '\n' || it == '\r' } -> Problem.CONTROL_CHAR
                r.length > MAX_READING || w.length > MAX_WORD -> Problem.TOO_LONG
                !r.all(::isReadingChar) -> Problem.READING_NOT_HIRAGANA
                e.pos == Pos.GODAN && (r.last() !in GODAN || w.last() != r.last()) -> Problem.GODAN_FORM
                e.pos == Pos.ICHIDAN && !(r.endsWith("る") && w.endsWith("る")) -> Problem.ICHIDAN_FORM
                e.pos == Pos.ADJECTIVE && !(r.endsWith("い") && w.endsWith("い")) -> Problem.ADJECTIVE_FORM
                else -> null
            }
        }

        /** TSV を読む。読めない行は飛ばして [Parsed.errors] に入れる。同じ読みと単語の 2 つ目からは飛ばす */
        fun parse(text: String): Parsed {
            val d = UserDictionary()
            val errors = ArrayList<String>()
            var duplicates = 0
            text.lineSequence().forEachIndexed { i, raw ->
                val line = raw.removePrefix("\uFEFF").trimEnd('\r')
                if (line.isBlank() || line.trimStart().startsWith("#")) return@forEachIndexed
                val cols = line.split('\t')
                val pos = if (cols.size >= 3 && cols[2].isNotBlank()) Pos.of(cols[2]) else Pos.NOUN
                val problem = when {
                    cols.size < 2 || pos == null -> Problem.EMPTY
                    else -> d.add(cols[0], cols[1], pos)
                }
                when (problem) {
                    null -> Unit
                    Problem.DUPLICATE -> duplicates++
                    else -> errors.add("${i + 1}: $line")
                }
            }
            return Parsed(d, errors, duplicates)
        }

        // ---- 品詞の代表語 (どれもエンジンの辞書にある語) ----

        private val NOUN_TMPL = mapOf(Pos.NOUN to ("ねこ" to "猫"), Pos.PERSON to ("やまだ" to "山田"), Pos.PLACE to ("とうきょう" to "東京"))

        /** 五段: 終止形の最後のかな → 代表語の読み・表記と、活用の語尾 (未然・連用・終止・仮定・意志・音便) */
        private val GODAN = mapOf(
            'う' to Triple("かう", "買う", "わいうえおっ"), 'く' to Triple("かく", "書く", "かきくけこい"),
            'ぐ' to Triple("およぐ", "泳ぐ", "がぎぐげごい"), 'す' to Triple("はなす", "話す", "さしすせそ"),
            'つ' to Triple("まつ", "待つ", "たちつてとっ"), 'ぬ' to Triple("しぬ", "死ぬ", "なにぬねのん"),
            'ぶ' to Triple("あそぶ", "遊ぶ", "ばびぶべぼん"), 'む' to Triple("よむ", "読む", "まみむめもん"),
            'る' to Triple("はしる", "走る", "らりるれろっ"),
        )

        /** 一段: 代表語 食べる の語尾 */
        private val ICHIDAN = listOf("", "る", "れ", "ろ", "よ")

        /** 形容詞: 代表語 高い の語尾 */
        private val ADJ = listOf("い", "く", "かっ", "けれ", "かろ", "き", "さ", "そう")

        private fun forms(e: Entry): List<Form> {
            val r = e.reading
            val w = e.word
            // 終わりの 1 字を語尾に替えた形を、代表語の同じ形と組にする
            fun stemForms(tr: String, ts: String, sufs: List<String>) =
                sufs.map { Form(r.dropLast(1) + it, w.dropLast(1) + it, tr.dropLast(1) + it, ts.dropLast(1) + it) }
            return when (e.pos) {
                Pos.GODAN -> GODAN[r.last()]?.let { (tr, ts, sufs) -> stemForms(tr, ts, sufs.map { it.toString() }) }.orEmpty()
                Pos.ICHIDAN -> stemForms("たべる", "食べる", ICHIDAN)
                Pos.ADJECTIVE -> stemForms("たかい", "高い", ADJ)
                else -> NOUN_TMPL[e.pos]?.let { (tr, ts) -> listOf(Form(r, w, tr, ts)) }.orEmpty()
            }
        }
    }
}
