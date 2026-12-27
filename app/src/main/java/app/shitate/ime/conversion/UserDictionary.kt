package app.shitate.ime.conversion

/**
 * ユーザー辞書: 読み (ひらがな) → 単語と品詞。
 *
 * - 登録した語は変換エンジンの辞書の語と同じく変換の網に入り、モデルが文脈で採点する ([forms])。
 *   品詞は、エンジンの辞書にある同じ品詞の代表語 (猫・山田・東京・書く・食べる・高い など) から品詞 ID とコストを写して決める。
 *   動詞と形容詞は、代表語の活用形と同じ語尾の形も作って入れる (ぐぐる/ググる → ググった・ググれば)
 * - 読みがちょうど一致したときは候補の前に出し ([lookup])、入力中は読みの頭が合えば予測にも出す ([completions])
 * - 語はパック ([packs]) に分けて持てる。どのパックの語も同じように使う (パックは候補にも並びにも関わらない)
 * - 組み立てて確定した語を自動で登録したもの ([addMissing]) には印 ([Entry.auto]) を付け、自分で登録した語と見分ける
 * - ファイルの形は TSV (読み <TAB> 単語 <TAB> 品詞 <TAB> パック <TAB> 印) ([serialize] / [parse])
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

    /**
     * 登録した語。[pack] は入れているパックの名前 (空ならパック無し)。
     * [auto] は自動で登録した語の印 ([UNKNOWN_PACK] パックの語だけに付く。移す・直す・パックの名前を変えると外れる)
     */
    data class Entry(val reading: String, val word: String, val pos: Pos = Pos.NOUN, val pack: String = "", val auto: Boolean = false)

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

    /** パックを作れない・名前を変えられない理由 */
    enum class PackProblem {
        /** 名前が空 */
        EMPTY,
        /** タブ・改行などの制御文字を含む */
        CONTROL_CHAR,
        /** 名前が長すぎる */
        TOO_LONG,
        /** 同じ名前のパックがもうある */
        DUPLICATE,
        /** パックの数が上限 */
        FULL,
    }

    private val list = ArrayList<Entry>()

    /** パックの名前 (作った順)。[list] の語の pack は、空か、ここにある名前のどちらか */
    private val packList = ArrayList<String>()

    val entries: List<Entry> get() = list.toList()
    val size: Int get() = list.size

    /** パックの名前 (作った順。語の無いパックもある) */
    val packs: List<String> get() = packList.toList()

    /** 語もパックも無いか (このときだけ、ファイルに残すものが無い) */
    val isEmpty: Boolean get() = list.isEmpty() && packList.isEmpty()

    /** 登録する。読みはひらがなにそろえる (カタカナで入れてもよい)。[pack] が無いパックなら、パック無しにする。できなければ理由 */
    fun add(reading: String, word: String, pos: Pos, pack: String = ""): Problem? {
        val e = Entry(normalizeReading(reading), word.trim(), pos, known(pack))
        check(e)?.let { return it }
        if (contains(e)) return Problem.DUPLICATE
        if (list.size >= MAX_ENTRIES) return Problem.FULL
        list.add(e)
        return null
    }

    /** [old] を差し替える (並びの位置はそのまま)。どこかを変えたら、自動で登録した印は外れる。できなければ理由 (そのときは何も変えない) */
    fun replace(old: Entry, reading: String, word: String, pos: Pos, pack: String = old.pack): Problem? {
        val i = list.indexOf(old)
        if (i < 0) return add(reading, word, pos, pack)
        val e = Entry(normalizeReading(reading), word.trim(), pos, known(pack))
        check(e)?.let { return it }
        if (list.withIndex().any { (j, x) -> j != i && x.reading == e.reading && x.word == e.word }) return Problem.DUPLICATE
        if (e != old.copy(auto = false)) list[i] = e
        return null
    }

    fun remove(e: Entry) {
        list.remove(e)
    }

    /** 語もパックも全部消す */
    fun clear() {
        list.clear()
        packList.clear()
    }

    /** 中身を [other] と同じにする (このオブジェクトを持っているところからも、そう見える) */
    fun resetTo(other: UserDictionary) {
        clear()
        list.addAll(other.list)
        packList.addAll(other.packList)
    }

    // ---- パック (どの操作も、語の並びは変えない) ----

    /** あるパックならその名前、無ければ空 (パック無し) */
    private fun known(pack: String): String = if (pack in packList) pack else ""

    /** 語の無いパックを作る。名前の前後の空白は除く。できなければ理由 */
    fun addPack(name: String): PackProblem? {
        val n = name.trim()
        checkPack(n)?.let { return it }
        if (n in packList) return PackProblem.DUPLICATE
        if (packList.size >= MAX_PACKS) return PackProblem.FULL
        packList.add(n)
        return null
    }

    /** パック [old] の名前を変える (中の語も一緒に)。もうある名前には変えられない (2 つのパックはまとめない)。できなければ理由 */
    fun renamePack(old: String, name: String): PackProblem? {
        val n = name.trim()
        checkPack(n)?.let { return it }
        val i = packList.indexOf(old)
        if (i < 0) return PackProblem.EMPTY
        if (n == old) return null
        if (n in packList) return PackProblem.DUPLICATE
        packList[i] = n
        list.replaceAll { if (it.pack == old) it.copy(pack = n, auto = false) else it }
        return null
    }

    /** パック [name] を消す。中の語は、[withWords] なら一緒に消し、そうでなければパック無しにする。消した語 */
    fun removePack(name: String, withWords: Boolean): List<Entry> {
        if (!packList.remove(name)) return emptyList()
        val words = list.filter { it.pack == name }
        if (withWords) {
            list.removeAll { it.pack == name }
            return words
        }
        list.replaceAll { if (it.pack == name) it.copy(pack = "", auto = false) else it }
        return emptyList()
    }

    /** [words] (読みと単語で見る) をパック [pack] (空ならパック無し) へ移す。無いパックなら何もしない。移した数 */
    fun move(words: Collection<Entry>, pack: String): Int {
        if (pack != known(pack)) return 0
        val keys = words.mapTo(HashSet()) { it.reading to it.word }
        var n = 0
        list.replaceAll {
            if (it.pack != pack && (it.reading to it.word) in keys) {
                n++
                it.copy(pack = pack, auto = false)
            } else it
        }
        return n
    }

    /**
     * [words] のうち、まだ無い語をパック [pack] に足す (自動で覚えた語を入れるのに使う)。無いパックは、足す語があるときだけ作る。
     * [UNKNOWN_PACK] に足した語には、自動で登録した印を付ける。登録済みの語は、パックも品詞も印も変えない。[pack] が空か、パックを作れなければ、語も足さない (自分で登録した語と混ざらないように)。足した数
     */
    fun addMissing(words: List<Entry>, pack: String): Int {
        val name = pack.trim()
        if (name.isEmpty()) return 0
        val seen = list.mapTo(HashSet()) { it.reading to it.word }
        val fresh = words
            .map { Entry(normalizeReading(it.reading), it.word.trim(), it.pos, name, auto = name == UNKNOWN_PACK) }
            .filter { check(it) == null && seen.add(it.reading to it.word) }
            .take(MAX_ENTRIES - list.size)
        if (fresh.isEmpty()) return 0
        if (name !in packList && addPack(name) != null) return 0
        list.addAll(fresh)
        return fresh.size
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

    /**
     * [merge] の結果: 足した語 ([added])、登録済みでパック無しだったのをパックに入れた語 ([packed])、作ったパック ([packs]) の数と、
     * 上限で作れなかったパック ([refusedPacks]) の数
     */
    data class Merged(val added: Int, val packed: Int, val packs: Int, val refusedPacks: Int) {
        val changed: Boolean get() = added > 0 || packed > 0 || packs > 0
    }

    /**
     * [other] のパックと語のうち、まだ無いものを足す。
     * 登録済みの語は、パック無しなら [other] のパックに入れ、もうパックに入っていれば動かさない。品詞は変えない。
     * 語が上限になっても、登録済みの語をパックに入れるのは続ける。足した語には、自動で登録した印を付けない
     */
    fun merge(other: UserDictionary): Merged {
        var newPacks = 0
        var refused = 0
        for (p in other.packList) when (addPack(p)) {
            null -> newPacks++
            PackProblem.FULL -> refused++
            else -> Unit
        }
        val index = HashMap<Pair<String, String>, Int>()
        list.forEachIndexed { i, e -> index[e.reading to e.word] = i }
        var added = 0
        var packed = 0
        for (e in other.list) {
            val pack = known(e.pack)
            val i = index[e.reading to e.word]
            if (i == null) {
                if (list.size >= MAX_ENTRIES) continue
                index[e.reading to e.word] = list.size
                list.add(e.copy(pack = pack, auto = false))
                added++
            } else if (pack.isNotEmpty() && list[i].pack.isEmpty()) {
                list[i] = list[i].copy(pack = pack)
                packed++
            }
        }
        return Merged(added, packed, newPacks, refused)
    }

    /** 変換の網に入れる形の一覧 */
    fun forms(): List<Form> = list.flatMap { forms(it) }

    /** ファイルの形にする。[marks] なら、自動で登録した印も 5 列目に書く (画面からの書き出しには入れない。前の版は 5 列目を読まない) */
    fun serialize(marks: Boolean = true): String = buildString {
        append(HEADER)
        for (p in packList) append(PACK_LINE).append(p).append('\n')
        for (e in list) {
            append(e.reading).append('\t').append(e.word).append('\t').append(e.pos.label)
            if (e.pack.isNotEmpty()) append('\t').append(e.pack)
            if (marks && e.auto) append('\t').append(AUTO_MARK)
            append('\n')
        }
    }

    /**
     * [parse] の結果: 読めた辞書と、読めない行 (「行番号: 中身」) と、重なって飛ばした行の数。
     * [packErrors] はパックの名前が使えない行 (「行番号: 中身」)。語の行なら、語はパック無しで読めている
     */
    class Parsed(val dictionary: UserDictionary, val errors: List<String>, val duplicates: Int, val packErrors: List<String>)

    companion object {
        /** 語の数の上限と、読み・単語の長さの上限 */
        const val MAX_ENTRIES = 10_000
        const val MAX_READING = 32
        const val MAX_WORD = 64

        /** パックの数と、名前の長さの上限 */
        const val MAX_PACKS = 100
        const val MAX_PACK = 20

        /** 組み立てて確定した語を、自動で入れるパック */
        const val UNKNOWN_PACK = "未知語"

        /** 自動で登録した語の行の 5 列目 */
        private const val AUTO_MARK = "自動"

        /** 読み込めるファイルの大きさの上限 (語とパックが全部最長でも約 3.7MB なので、書き出したものは必ず読める) */
        const val MAX_FILE_BYTES = 4_000_000

        /** パックの行の頭。前の版は # で始まる行を読み飛ばすので、語はそのまま読める */
        private const val PACK_LINE = "#pack\t"

        private const val HEADER =
            "# Shitate IME のユーザー辞書\n" +
                "# 1 行 1 語: 読み <TAB> 単語 <TAB> 品詞。# で始まる行と空行は読み飛ばす。\n" +
                "#   品詞: 名詞 / 人名 / 地名 / 動詞 (五段) / 動詞 (一段) / 形容詞 (省略すると名詞)\n" +
                "#   動詞と形容詞は終止形で書く (例: ぐぐる<TAB>ググる<TAB>動詞 (五段))\n" +
                "# パックに分けるときは、「#pack<TAB>パックの名前」の行を書き、語の行の 4 列目にパックの名前を書く (無ければパック無し)。\n"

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

        /** パックの名前にできる形か (前後の空白を除いたものを渡す。重なりと数は見ない) */
        private fun checkPack(name: String): PackProblem? = when {
            name.isEmpty() -> PackProblem.EMPTY
            name.any { it.isISOControl() } -> PackProblem.CONTROL_CHAR
            name.length > MAX_PACK -> PackProblem.TOO_LONG
            else -> null
        }

        /**
         * TSV を読む。読めない行は飛ばして [Parsed.errors] に入れる。同じ読みと単語の 2 つ目からは飛ばす。
         * 4 列目は、パックの行 ([PACK_LINE]) が 1 つでもあるときだけパックの名前として読む
         * (Google 日本語入力の書き出しは 4 列目がコメントなので、取り違えないように)
         */
        fun parse(text: String): Parsed {
            val d = UserDictionary()
            val errors = ArrayList<String>()
            val packErrors = ArrayList<String>()
            var duplicates = 0
            // 読んだ語 (1 行ごとに全部の語と比べると、10,000 語で画面が固まる)
            val seen = HashSet<Pair<String, String>>()
            val lines = text.lineSequence().map { it.removePrefix("\uFEFF").trimEnd('\r') }.toList()
            // 先にパックの行だけを読む (語の行より後ろにあってもよい)
            var hasPacks = false
            lines.forEachIndexed { i, line ->
                if (!line.startsWith(PACK_LINE)) return@forEachIndexed
                hasPacks = true
                val problem = d.addPack(line.split('\t')[1])
                if (problem != null && problem != PackProblem.DUPLICATE) packErrors.add("${i + 1}: $line")
            }
            lines.forEachIndexed { i, line ->
                if (line.isBlank() || line.trimStart().startsWith("#")) return@forEachIndexed
                val cols = line.split('\t')
                val pos = if (cols.size >= 3 && cols[2].isNotBlank()) Pos.of(cols[2]) else Pos.NOUN
                val problem = if (cols.size < 2 || pos == null) Problem.EMPTY else {
                    val e = Entry(normalizeReading(cols[0]), cols[1].trim(), pos)
                    val key = e.reading to e.word
                    check(e) ?: when {
                        key in seen -> Problem.DUPLICATE
                        d.list.size >= MAX_ENTRIES -> Problem.FULL
                        else -> {
                            seen.add(key)
                            d.list.add(e)
                            null
                        }
                    }
                }
                when (problem) {
                    null -> {
                        val pack = if (hasPacks) cols.getOrNull(3)?.trim().orEmpty() else ""
                        if (pack.isNotEmpty()) {
                            // パックの行に無い名前なら、ここで作る。作れなければ、語はパック無しのまま
                            if (pack !in d.packList && d.addPack(pack) != null) packErrors.add("${i + 1}: $line")
                            val auto = pack == UNKNOWN_PACK && cols.getOrNull(4)?.trim() == AUTO_MARK && pack in d.packList
                            d.list[d.list.lastIndex] = d.list.last().copy(pack = d.known(pack), auto = auto)
                        }
                    }
                    Problem.DUPLICATE -> duplicates++
                    else -> errors.add("${i + 1}: $line")
                }
            }
            return Parsed(d, errors, duplicates, packErrors)
        }

        /** [entries] の読みと単語の組と、変換に入れる活用形 ([forms]) の組 */
        fun surfacesOf(entries: Collection<Entry>): Set<Pair<String, String>> {
            val out = HashSet<Pair<String, String>>()
            for (e in entries) {
                out.add(e.reading to e.word)
                for (f in forms(e)) out.add(f.reading to f.surface)
            }
            return out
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
