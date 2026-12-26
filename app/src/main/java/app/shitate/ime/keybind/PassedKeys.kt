package app.shitate.ime.keybind

/**
 * 入力欄が選ばれていないときに、かな入力のままアプリへ渡した文字の控え。
 *
 * 欄が無いときのキーは IME が受けずにアプリへ渡すが、Android はそのキーで欄を選び、同じキーを欄にも渡す。
 * そのため打ち始めの 1 文字だけが英字のまま欄に入る。欄が始まったときに [take] で、渡した文字が欄に入ったかを確かめ、
 * 入っていれば変換前の文字列として受け直す。
 *
 * もとからある文字と取り違えないように、文字が同じだけでは受け直さない。カーソルが渡した字数だけ進んだ知らせ ([moved]) も要る。
 * 控えた文字は保存もログにも出さない。時刻はミリ秒 (進み続ける時計)。
 */
class PassedKeys {
    private val chars = StringBuilder()
    private var packageName: String? = null
    private var lastAt = 0L

    /** 控えている間のカーソルの始めと今の位置。知らせがまだ無ければ -1 */
    private var from = -1
    private var to = -1

    /** 受け直せないと決まった (字数を超えた、カーソルの動きが合わない)。控えを捨てるまで、続きの文字も受け直さない */
    private var broken = false

    /** アプリへ渡した文字を控える */
    fun add(ch: Char, packageName: String?, now: Long) {
        if (now - lastAt > EXPIRE_MS || packageName != this.packageName) clear()
        this.packageName = packageName
        lastAt = now
        if (chars.length >= MAX_CHARS) broken = true else chars.append(ch)
    }

    /**
     * カーソルが動いた知らせ。位置が分からない・文字列を選んでいる・前の知らせとつながらない・前へ進んでいない・
     * ここまでに渡した字数より多く進んだなら、受け直さない (多く進んだ分を、後から打った文字の分と数えないように)
     */
    fun moved(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int) {
        if (chars.isEmpty()) return
        val known = oldStart >= 0 && oldStart == oldEnd && newStart == newEnd
        if (!known || newStart <= oldStart || (to >= 0 && oldStart != to)) {
            broken = true
            return
        }
        if (from < 0) from = oldStart
        to = newStart
        if (to - from > chars.length) broken = true
    }

    /** 別のアプリの欄が始まったら捨てる */
    fun keepFor(packageName: String?) {
        if (packageName != this.packageName) clear()
    }

    fun clear() {
        chars.setLength(0)
        packageName = null
        lastAt = 0L
        from = -1
        to = -1
        broken = false
    }

    /**
     * 文字の欄が始まったときに、受け直す文字を返す (受け直さないなら null)。どちらでも控えは捨てる。
     * [selStart]・[selEnd] は欄が始まったときのカーソルの位置、[before] はカーソルの前の文字を読む処理 (ほかの条件が合うときだけ呼ぶ)。
     * 読んだときのカーソルが [selStart] から動いていたら、アプリが欄を書き換えたので受け直さない
     */
    fun take(packageName: String?, selStart: Int, selEnd: Int, now: Long, before: (Int) -> Before?): String? {
        val text = chars.toString()
        val inserted = text.isNotEmpty() && !broken && packageName == this.packageName && now - lastAt <= EXPIRE_MS &&
            from >= 0 && to - from == text.length && selStart == to && selEnd == to
        clear()
        val read = (if (inserted) before(text.length) else null) ?: return null
        return if (read.cursor == selStart && read.text == text) text else null
    }

    /** カーソルの前の文字 [text] と、それを読んだときのカーソルの位置 [cursor] (欄の先頭から) */
    class Before private constructor(val text: String, val cursor: Int) {
        companion object {
            /**
             * 欄の [offset] 文字目から始まる [text] から、カーソルの前の [length] 文字を取り出す。[selStart]・[selEnd] は [text] の中の位置。
             * 位置が分からない ([offset] が負など)・文字列を選んでいる・文字が足りないなら null
             */
            fun of(text: CharSequence?, offset: Int, selStart: Int, selEnd: Int, length: Int): Before? {
                if (text == null || offset < 0 || selStart != selEnd || selStart < length || selStart > text.length) return null
                return Before(text.substring(selStart - length, selStart), offset + selStart)
            }
        }
    }

    companion object {
        const val MAX_CHARS = 8
        const val EXPIRE_MS = 1000L
    }
}
