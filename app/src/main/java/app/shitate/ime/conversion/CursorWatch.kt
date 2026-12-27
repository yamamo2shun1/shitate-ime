package app.shitate.ime.conversion

/**
 * IME が何も書かないのにカーソルが動いた (画面をタップしたなど) ことを、カーソルの位置の知らせ (onUpdateSelection) から見つける。
 *
 * 知らせは、書いてから遅れて届き、続けて書いたときは前の分も後から届く。書いてから初めの知らせと、[SETTLE_MS] 以内の知らせは、
 * 書いた分とみなす。時刻はミリ秒 (起動からの時間)。
 *
 * Android に依存しない (単体テストで確かめる)。
 */
class CursorWatch {
    /** 書いた分が落ち着いたときのカーソルの位置。知らせがまだ無ければ null */
    private var settled: Int? = null
    private var wroteAt = 0L

    /** 入力欄に書いた・キーをアプリに渡した (カーソルが動く) */
    fun wrote(now: Long) {
        settled = null
        wroteAt = now
    }

    /** 入力中・変換中の知らせが届いた (カーソルは変換前の文字列と一緒に動く) */
    fun composing() {
        settled = null
    }

    /** カーソルが [position] にあると知らせが届いた。IME が書いていないのに動いていたら true */
    fun moved(position: Int, now: Long): Boolean {
        val from = settled
        settled = position
        return from != null && now - wroteAt >= SETTLE_MS && position != from
    }

    private companion object {
        const val SETTLE_MS = 200L
    }
}
