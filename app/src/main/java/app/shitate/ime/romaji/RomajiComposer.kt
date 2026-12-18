package app.shitate.ime.romaji

/**
 * 打ったキーを [RomajiTable] でかなにしていく、変換前の文字列 (未確定の読み) の状態。
 *
 * - [kana]: かなになった部分
 * - [pending]: まだかなになっていないキー (「k」「ky」など)
 * - [keys] / [spanEnd]: 打ったキーの並びと、かなの i 文字目がキーの何文字目までで決まったか。
 *   変換エンジンの kkc_set_keys (英字のまま打った語・打ち間違いの直し) に渡すためのもの
 *
 * 句読点と、表に無い数字・記号の形は [style] で決める ([InputStyle])。
 *
 * Android に依存しない (単体テストで確かめる)。
 */
class RomajiComposer(var table: RomajiTable, var style: InputStyle = InputStyle()) {
    private val kanaBuf = StringBuilder()
    private val spans = ArrayList<Int>()
    private val keyBuf = StringBuilder()
    private var pendingBuf = ""

    val kana: String get() = kanaBuf.toString()
    val pending: String get() = pendingBuf
    val keys: String get() = keyBuf.toString()
    val spanEnd: IntArray get() = spans.toIntArray()

    /** 画面に出す変換前の文字列 (かな + まだかなになっていないキー) */
    val display: String get() = kanaBuf.toString() + pendingBuf

    val isEmpty: Boolean get() = kanaBuf.isEmpty() && pendingBuf.isEmpty()

    /** 1 文字打つ。英字の大文字は小文字として表を引く */
    fun input(ch: Char) {
        val c = if (ch in 'A'..'Z') ch.lowercaseChar() else ch
        keyBuf.append(c)
        feed(c)
    }

    private fun feed(c: Char) {
        // 数字に続く , . は句読点にせず、数字と同じ幅の , . にする (3.14、1,000)
        if (pendingBuf.isEmpty() && kanaBuf.lastOrNull()?.let { it in '0'..'9' || it in '０'..'９' } == true) {
            style.numberSeparator(c)?.let {
                emit(it.toString(), "")
                return
            }
        }
        val s = pendingBuf + c
        // まだ続きがありうる (「k」→「ky」→「kya」)。ぴったり合う項目があっても待つ (「n」のあとの「na」など)
        if (table.isPrefix(s)) {
            pendingBuf = s
            return
        }
        val e = table.exact(s)
        if (e != null) {
            emit(style.punctuate(e.output), e.pending)
            return
        }
        // pending + c ではつながらない: いまの pending を片付けてから c を打ち直す
        if (pendingBuf.isNotEmpty()) {
            flushPending()
            feed(c)
            return
        }
        // 表に無い 1 文字はそのまま (数字・記号は設定で全角にする)
        emit(style.literal(c).toString(), "")
    }

    /** かなを出し、残す文字を pending にする */
    private fun emit(output: String, rest: String) {
        pendingBuf = rest
        val decidedKeys = keyBuf.length - rest.length
        for (ch in output) {
            kanaBuf.append(ch)
            spans.add(decidedKeys)
        }
    }

    /**
     * かなをそのまま足す (画面のキーボードのフリック)。表は引かず、打ったキーもそのかなにする。
     * まだかなになっていないキーがあれば、先にかなにしきる
     */
    fun inputKana(text: String) {
        if (text.isEmpty()) return
        flushPending()
        for (ch in text) {
            keyBuf.append(ch)
            kanaBuf.append(ch)
            spans.add(keyBuf.length)
        }
    }

    /**
     * 最後のかな 1 字を [change] で変える (画面のキーボードの「゛゜小」)。変えられたら true。
     * まだかなになっていないキーがあるとき・かなが無いとき・[change] が null を返したときは変えない
     */
    fun changeLast(change: (Char) -> Char?): Boolean {
        if (pendingBuf.isNotEmpty() || kanaBuf.isEmpty()) return false
        val old = kanaBuf[kanaBuf.length - 1]
        val new = change(old) ?: return false
        kanaBuf.setCharAt(kanaBuf.length - 1, new)
        // フリックで打った字はキーも同じ字なので、キーの方も合わせる
        if (keyBuf.isNotEmpty() && keyBuf[keyBuf.length - 1] == old) keyBuf.setCharAt(keyBuf.length - 1, new)
        return true
    }

    /** pending をかなにしきる (「n」→「ん」。表に無ければキーのまま) */
    fun flushPending() {
        var guard = 0
        while (pendingBuf.isNotEmpty() && guard++ < 8) {
            val e = table.exact(pendingBuf)
            if (e != null && e.pending != pendingBuf) {
                emit(style.punctuate(e.output), e.pending)
            } else {
                emit(pendingBuf, "")
            }
        }
    }

    /** 1 文字消す。pending があればキーを 1 つ、無ければかなを 1 字 */
    fun backspace() {
        if (pendingBuf.isNotEmpty()) {
            pendingBuf = pendingBuf.dropLast(1)
            if (keyBuf.isNotEmpty()) keyBuf.setLength(keyBuf.length - 1)
            return
        }
        if (kanaBuf.isEmpty()) return
        kanaBuf.setLength(kanaBuf.length - 1)
        spans.removeAt(spans.size - 1)
        keyBuf.setLength(spans.lastOrNull() ?: 0)
    }

    /**
     * かなの先頭 [n] 字と、それに当たるキーを除く (変換中に前の文節を確定したとき)。
     * まだかなになっていないキー (pending) があるときは何もしない (変換を始めるときにかなにしきっている)
     */
    fun dropKana(n: Int) {
        if (n <= 0 || pendingBuf.isNotEmpty()) return
        if (n >= kanaBuf.length) {
            clear()
            return
        }
        val cut = spans[n - 1].coerceAtMost(keyBuf.length)
        kanaBuf.delete(0, n)
        keyBuf.delete(0, cut)
        val rest = spans.subList(n, spans.size).map { it - cut }
        spans.clear()
        spans.addAll(rest)
    }

    /** 中身の控え ([save] / [restore]。確定を取り消したときに読みを戻すため) */
    class State internal constructor(val kana: String, internal val keys: String, internal val spans: List<Int>, internal val pending: String)

    fun save(): State = State(kana, keys, spans.toList(), pendingBuf)

    fun restore(s: State) {
        kanaBuf.setLength(0)
        kanaBuf.append(s.kana)
        keyBuf.setLength(0)
        keyBuf.append(s.keys)
        spans.clear()
        spans.addAll(s.spans)
        pendingBuf = s.pending
    }

    /** 読みを [kana] にする (打ったキーは分からないので空。再変換のとき) */
    fun setKana(kana: String) {
        clear()
        kanaBuf.append(kana)
        repeat(kana.length) { spans.add(0) }
    }

    /** 確定する文字列を返して空にする (pending はかなにしきる) */
    fun commit(): String {
        flushPending()
        val s = kanaBuf.toString()
        clear()
        return s
    }

    fun clear() {
        kanaBuf.setLength(0)
        spans.clear()
        keyBuf.setLength(0)
        pendingBuf = ""
    }
}
