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

    /** カーソルが動いた知らせ。位置が分からない・文字列を選んでいる・前の知らせとつながらない・前へ進んでいないなら、受け直さない */
    fun moved(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int) {
        if (chars.isEmpty()) return
        val known = oldStart >= 0 && oldStart == oldEnd && newStart == newEnd
        if (!known || newStart <= oldStart || (to >= 0 && oldStart != to)) {
            broken = true
            return
        }
        if (from < 0) from = oldStart
        to = newStart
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
     * [selStart]・[selEnd] は欄のカーソルの位置、[textBefore] はカーソルの前の文字を読む処理 (ほかの条件が合うときだけ呼ぶ)
     */
    fun take(packageName: String?, selStart: Int, selEnd: Int, now: Long, textBefore: (Int) -> CharSequence?): String? {
        val text = chars.toString()
        val inserted = text.isNotEmpty() && !broken && packageName == this.packageName && now - lastAt <= EXPIRE_MS &&
            from >= 0 && to - from == text.length && selStart == to && selEnd == to
        clear()
        return if (inserted && textBefore(text.length)?.toString() == text) text else null
    }

    companion object {
        const val MAX_CHARS = 8
        const val EXPIRE_MS = 1000L
    }
}
