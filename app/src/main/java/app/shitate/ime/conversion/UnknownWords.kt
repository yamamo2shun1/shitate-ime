package app.shitate.ime.conversion

/**
 * 組み立てて確定した未知語の候補を集める: 続けて確定した漢字・カタカナの断片をつないで 1 語とみなす (「煌」「星」「学園」→「煌星学園」)。
 *
 * - 確定した文字列を [Piece] に分けて順に持つ (メモリの中だけ。この入力欄の中だけ)
 * - 集めたものがまだ入力欄にあるかは、次の変換の左右の文 ([commit]) か、Enter を渡す前のカーソルの前後の文 ([enter]) と照らして確かめる。
 *   集め始めたときの直前の文から続けて合うかを見る (前にある同じ語と取り違えない)。
 *   合わなければ (カーソルを動かした・途中だけ消した・[WINDOW] 字より前になったなど) 捨てる
 * - 語の終わりが分かり、残っていると確かめられた語を返す。知っている語かどうかは、ここでは見ない
 *   ([app.shitate.ime.engine.UnknownWordSync])
 *
 * Android に依存しない (単体テストで確かめる)。
 */
class UnknownWords {
    /** 確定した文字列の一部。[reading] があれば語の断片、無ければ断片でないもの (ひらがな・記号・付属語・予測の語など) */
    data class Piece(val reading: String?, val surface: String)

    /** 集めた語と、その断片。[version] は集め始めたときの学習の版 */
    data class Word(val reading: String, val surface: String, val parts: List<Piece>, val version: Int)

    private val pieces = ArrayList<Piece>()

    /** [pieces] の頭の前の文 (終わりの [WINDOW] 字まで。それより短ければ、入力欄の頭からの全部) */
    private var base = ""

    /** カーソルの後ろの字が、語の続きになる字か (最後の確定のとき) */
    private var joinedAfter = false

    /** 集めたものが入力欄に残っているか分からない (キーをアプリに渡した・確定を取り消したなど) */
    private var doubtful = false

    /** 前に確かめてから、集めたものの後ろから消した字数 (拡張漢字も 1 字)。分からない・カーソルが動いたなら null */
    private var deleted: Int? = 0

    private var version = 0

    fun clear() {
        pieces.clear()
        base = ""
        joinedAfter = false
        doubtful = false
        deleted = 0
    }

    /**
     * 変換を確定した。[left] / [right] は変換を始めたときの左右の文、[segments] は確定した文節、[version] はいまの学習の版。
     * [done] (入力先に書けた) でなければ、その分は集めない。残っていると確かめられて、終わりの分かった語を返す
     */
    fun commit(left: String, right: String, segments: List<Conversion.Segment>, version: Int, done: Boolean): List<Word> {
        if (!done) {
            unsure()
            return emptyList()
        }
        startAt(version)
        confirm(left.takeLast(WINDOW), right)
        val words = takeClosed()
        if (pieces.isEmpty()) base = left.takeLast(WINDOW)
        val text = segments.joinToString("") { it.current }
        if (BracketPairs.isPair(text)) pieces.add(Piece(null, typed(text))) else pieces.addAll(split(segments))
        joinedAfter = startsJoined(right)
        trim()
        return words
    }

    /** 変換しないで [text] を入れた (かな・予測の語・記号など)。語の切れ目になる。[done] は入力先に書けたか */
    fun plain(text: String, done: Boolean) {
        if (pieces.isEmpty() || text.isEmpty()) return
        if (!done) return unsure()
        pieces.add(Piece(null, typed(text)))
        trim()
    }

    /** 括弧の対を確定すると、カーソルを間に置くので、カーソルの前には開きだけがある (置けなかったときの閉じは、後ろに入った文字とみなす) */
    private fun typed(text: String): String = if (BracketPairs.isPair(text)) text.take(1) else text

    /** 集めたものが残っているか分からなくなった。次の変換の確定か Enter で確かめられるまで、数えない */
    fun unsure() {
        doubtful = pieces.isNotEmpty()
    }

    /**
     * カーソルの前の [count] 字を消した (⌫ をアプリに渡した・確定を取り消したなど)。何字か分からなければ null (Ctrl+⌫・選んだ文字列を消したなど)。
     * 同じ行のくり返しでは、消した後の文が消す前と同じに見えることがあるので、字数も照らす
     */
    fun deleted(count: Int?) {
        if (pieces.isEmpty()) return
        unsure()
        deleted = deleted?.let { n -> count?.let { n + it } }
    }

    /**
     * IME が書いていないのにカーソルが動いた (画面をタップしたなど)。同じ行のくり返しでは、動いた先の文も同じに見えることがあるので、
     * 入力欄の頭まで見えていなければ、次に確かめるときに捨てる。消えてはいないので、欄を離れるときは数える
     */
    fun moved() {
        if (pieces.isNotEmpty()) deleted = null
    }

    /** 集めたものが無いか (無ければ、Enter の前にカーソルの前の文を読まなくてよい) */
    val isEmpty: Boolean get() = pieces.isEmpty()

    /** ためている字数 (テストで、上限があることを確かめる) */
    internal val held: Int get() = base.length + pieces.sumOf { it.surface.length }

    /**
     * Enter をアプリに渡す。[before] / [after] はカーソルの前 ([WINDOW] 字) と後ろ (1 字以上) の文。
     * 残っている語を返し、集めたものを空にする。[after] を読めなければ (null)、語の終わりが分からないので数えない
     */
    fun enter(before: String, after: String?, version: Int): List<Word> {
        startAt(version)
        if (after == null) clear()
        confirm(before, after.orEmpty())
        joinedAfter = startsJoined(after.orEmpty())
        return takeAll()
    }

    /** 欄を離れる。[active] は変換中・入力中か。残っているか分からないものは数えない。集めたものを空にする */
    fun leave(active: Boolean, version: Int): List<Word> {
        startAt(version)
        if (active || doubtful) clear()
        return takeAll()
    }

    /** 版が変わっていれば (リセット・設定の切り替え・復元)、集めたものを捨てる */
    private fun startAt(v: Int) {
        if (v != version) clear()
        version = v
    }

    /**
     * 集めたものが [before] (カーソルの前の文。[WINDOW] 字まで) に残っているかを、直前の文 [base] から続けて照らす。
     * 終わりの断片が消えていれば残っている分までに戻し、後ろに別の文字が入っていれば切れ目として足す。
     * [WINDOW] 字より前にあって見えない断片は、[base] に移して語にしない。
     * 合わない・合い方が 1 つに決まらない・カーソルを動かしただけ (消えたはずの断片が [after] にある) なら捨てる
     */
    private fun confirm(before: String, after: String) {
        val count = deleted
        doubtful = false
        deleted = 0
        if (pieces.isEmpty()) return
        val all = base + pieces.joinToString("") { it.surface }
        val (start, end) = align(before, all, count) ?: return clear()
        val extra = before.substring(end - start)
        var n = 0
        var at = base.length
        while (n < pieces.size && at + pieces[n].surface.length <= end) at += pieces[n++].surface.length
        if (at != end) return clear()
        if (n < pieces.size) {
            val moved = after.isNotEmpty() && after.codePointAt(0) == all.codePointAt(end)
            if (moved || extra.isNotEmpty()) return clear()
            pieces.subList(n, pieces.size).clear()
        }
        if (extra.isNotEmpty()) pieces.add(Piece(null, extra))
        var head = base.length
        while (start > 0 && pieces.isNotEmpty() && head <= start) {
            head += pieces[0].surface.length
            dropFirst()
        }
    }

    /**
     * [before] が、[all] (直前の文と集めたもの) のどこから見えているかと、どこまで残っているか。直前の文が変わっていれば null。
     * 入力欄の頭まで見えていれば、頭から比べる。そうでなければ、消した分と後から入った分だけずれるので、合う所を探す:
     * 終わりから消えた字数が [deleted] と同じ合い方だけを見る (同じ行のくり返しで、別の行と取り違えない。字数が分からなければ null)。
     * 後から入った文字の無い合い方を先に見て、2 つ以上あれば (同じ字の繰り返しなど) 決められないので null
     */
    private fun align(before: String, all: String, deleted: Int?): Pair<Int, Int>? {
        fun end(start: Int): Int {
            var n = 0
            while (n < before.length && start + n < all.length && before[n] == all[start + n]) n++
            return start + n
        }
        if (before.length < WINDOW) {
            val end = end(0)
            return if (base.length < WINDOW && end >= base.length) 0 to end else null
        }
        val found = all.indices.map { it to end(it) }.filter { (start, end) ->
            end >= base.length && end - start >= minOf(EVIDENCE, all.length) && all.codePointCount(end, all.length) == deleted
        }
        val exact = found.filter { (start, end) -> end - start == before.length }
        return exact.ifEmpty { found }.singleOrNull()
    }

    /** 初めの断片を、直前の文に移す (もう語にしない) */
    private fun dropFirst() {
        base = (base + pieces.removeAt(0).surface.takeLast(WINDOW)).takeLast(WINDOW)
    }

    /** 照らし合わせられる範囲より前の分を捨てる (長い貼り付けや、続けた入力をためない) */
    private fun trim() {
        var total = pieces.sumOf { it.surface.length }
        while (total > MAX_HELD) {
            total -= pieces[0].surface.length
            dropFirst()
        }
    }

    /** 終わりの分かった語を取り出し、まだ続くかもしれない終わりの断片だけを残す */
    private fun takeClosed(): List<Word> {
        val open = pieces.indexOfLast { it.reading == null } + 1
        if (open == 0) return emptyList()
        val words = words(pieces.subList(0, open), joinedAfter = false)
        repeat(open) { dropFirst() }
        return words
    }

    private fun takeAll(): List<Word> = words(pieces, joinedAfter).also { clear() }

    /** 続いた断片を 1 語にする。前後に漢字・カタカナが続く語 (長い語の途中)、数や長さの合わない語は除く */
    private fun words(list: List<Piece>, joinedAfter: Boolean): List<Word> {
        val out = ArrayList<Word>()
        var i = 0
        while (i < list.size) {
            if (list[i].reading == null) {
                i++
                continue
            }
            var end = i
            while (end < list.size && list[end].reading != null) end++
            val before = endsJoined(if (i == 0) base else list[i - 1].surface)
            val after = if (end == list.size) joinedAfter else isWordChar(list[end].surface.codePointAt(0))
            val parts = list.subList(i, end).toList()
            val reading = parts.joinToString("") { it.reading.orEmpty() }
            val surface = parts.joinToString("") { it.surface }
            if (!before && !after && parts.size in PARTS && reading.length in READING && length(surface) in SURFACE) {
                out.add(Word(reading, surface, parts, version))
            }
            i = end
        }
        return out
    }

    companion object {
        /** カーソルの前の文を読む字数 (変換の左の文と同じ) */
        const val WINDOW = 40

        /** 入力欄の頭が見えないときに、合っているとみなす字数 */
        private const val EVIDENCE = 8

        /** 断片をためる字数の上限。終わりを消してから照らすことがあるので、[WINDOW] より多く持つ */
        private const val MAX_HELD = WINDOW * 2

        /** 1 語とみなす断片の数と、読み・表記の字数 */
        private val PARTS = 2..8
        private val READING = 2..16
        private val SURFACE = 2..12

        /** 確定した文節を断片に分ける。付属語の付いた文節は、頭の語と付属語に分ける (分け方が分からなければ、全体が切れ目) */
        internal fun split(segments: List<Conversion.Segment>): List<Piece> {
            val out = ArrayList<Piece>()
            for (s in segments) {
                val text = s.current
                if (text.isEmpty()) continue
                val tail = s.tail
                if (tail.isNotEmpty() && s.headLength in 1 until s.reading.length && text.length > tail.length && text.endsWith(tail)) {
                    out.add(pieceOf(s.reading.substring(0, s.headLength), text.dropLast(tail.length)))
                    out.add(Piece(null, tail))
                } else {
                    out.add(pieceOf(s.reading, text))
                }
            }
            return out
        }

        private fun pieceOf(reading: String, surface: String): Piece {
            val word = reading.isNotEmpty() && reading.all { it in 'ぁ'..'ゖ' || it == 'ー' } && surface.codePoints().allMatch(::isWordChar)
            return Piece(if (word) reading else null, surface)
        }

        /** 字数 (拡張漢字も 1 字と数える) */
        fun length(s: String): Int = s.codePointCount(0, s.length)

        private fun endsJoined(s: String) = s.isNotEmpty() && isWordChar(s.codePointBefore(s.length))

        private fun startsJoined(s: String) = s.isNotEmpty() && isWordChar(s.codePointAt(0))

        /** 語の断片になる字: 漢字 (拡張漢字・互換漢字も)・カタカナ・ー・々 */
        private fun isWordChar(c: Int): Boolean =
            c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF || c in 0xF900..0xFAFF || c in 0x20000..0x3FFFF ||
                c in 0x30A1..0x30FA || c == 'ー'.code || c == '々'.code
    }
}
