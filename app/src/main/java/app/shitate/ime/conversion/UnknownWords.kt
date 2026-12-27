package app.shitate.ime.conversion

/**
 * 組み立てて確定した未知語の候補を集める: 続けて確定した漢字・カタカナの断片をつないで 1 語とみなす (「煌」「星」「学園」→「煌星学園」)。
 *
 * - 確定した文字列を [Piece] に分けて順に持つ (メモリの中だけ。この入力欄の中だけ)
 * - 集めたものがまだ入力欄にあるかは、次の変換の左の文 ([commit]) か、Enter を渡す前のカーソルの前の文 ([enter]) と照らして確かめる。
 *   合わなければ (カーソルを動かした・途中だけ消したなど) 捨てる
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

    /** [pieces] の頭の前の字が、語の続きになる字か */
    private var joinedBefore = false

    /** カーソルの後ろの字が、語の続きになる字か (最後の確定のとき) */
    private var joinedAfter = false

    /** 集めたものが入力欄に残っているか分からない (キーをアプリに渡した・確定を取り消したなど) */
    private var doubtful = false

    private var version = 0

    fun clear() {
        pieces.clear()
        joinedBefore = false
        joinedAfter = false
        doubtful = false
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
        confirm(left)
        val words = takeClosed()
        if (pieces.isEmpty()) joinedBefore = left.isNotEmpty() && isWordChar(left.codePointBefore(left.length))
        val text = segments.joinToString("") { it.current }
        if (BracketPairs.isPair(text)) pieces.add(Piece(null, typed(text))) else pieces.addAll(split(segments))
        joinedAfter = right.isNotEmpty() && isWordChar(right.codePointAt(0))
        return words
    }

    /** 変換しないで [text] を入れた (かな・予測の語・記号など)。語の切れ目になる。[done] は入力先に書けたか */
    fun plain(text: String, done: Boolean) {
        if (pieces.isEmpty() || text.isEmpty()) return
        if (done) pieces.add(Piece(null, typed(text))) else unsure()
    }

    /** 括弧の対を確定すると、カーソルを間に置くので、カーソルの前には開きだけがある (置けなかったときの閉じは、後ろに入った文字とみなす) */
    private fun typed(text: String): String = if (BracketPairs.isPair(text)) text.take(1) else text

    /** 集めたものが残っているか分からなくなった。次の変換の確定か Enter で確かめられるまで、数えない */
    fun unsure() {
        doubtful = pieces.isNotEmpty()
    }

    /** 集めたものが無いか (無ければ、Enter の前にカーソルの前の文を読まなくてよい) */
    val isEmpty: Boolean get() = pieces.isEmpty()

    /** Enter をアプリに渡す。[before] はカーソルの前の文 ([WINDOW] 字)。残っている語を返し、集めたものを空にする */
    fun enter(before: String, version: Int): List<Word> {
        startAt(version)
        confirm(before)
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
     * 集めたものが [before] (カーソルの前の文) の終わりに残っているかを見る。終わりの断片が消えていれば残っている分までに戻し、
     * 後ろに別の文字が入っていれば切れ目として足す。どれにも合わなければ捨てる
     */
    private fun confirm(before: String) {
        doubtful = false
        if (pieces.isEmpty()) return
        val texts = pieces.runningFold("") { t, p -> t + p.surface }
        val whole = texts.last()
        for (n in pieces.size downTo 1) {
            if (endsWith(before, texts[n])) {
                while (pieces.size > n) pieces.removeAt(pieces.lastIndex)
                return
            }
            val at = if (n == pieces.size) before.lastIndexOf(whole) else -1
            if (at >= 0) {
                pieces.add(Piece(null, before.substring(at + whole.length)))
                return
            }
        }
        clear()
    }

    /** 終わりが [text] か。[before] は [WINDOW] 字までしか読んでいないので、それより長ければ、読めた分で見る */
    private fun endsWith(before: String, text: String) =
        before.endsWith(text) || (before.length >= WINDOW && text.endsWith(before))

    /** 終わりの分かった語を取り出し、まだ続くかもしれない終わりの断片だけを残す */
    private fun takeClosed(): List<Word> {
        val open = pieces.indexOfLast { it.reading == null } + 1
        if (open == 0) return emptyList()
        val words = words(pieces.subList(0, open), joinedAfter = false)
        joinedBefore = endsJoined(pieces[open - 1].surface)
        pieces.subList(0, open).clear()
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
            val before = if (i == 0) joinedBefore else endsJoined(list[i - 1].surface)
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

        private fun endsJoined(s: String) = isWordChar(s.codePointBefore(s.length))

        /** 語の断片になる字: 漢字 (拡張漢字・互換漢字も)・カタカナ・ー・々 */
        private fun isWordChar(c: Int): Boolean =
            c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF || c in 0xF900..0xFAFF || c in 0x20000..0x3FFFF ||
                c in 0x30A1..0x30FA || c == 'ー'.code || c == '々'.code
    }
}
