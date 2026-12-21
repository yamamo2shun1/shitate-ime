package app.shitate.ime.conversion

/**
 * 再変換の読みを決めるための、最近確定した文字列の履歴 (文節ごとの読みと表記)。
 *
 * 変換エンジンには表記から読みを出す機能が無いので、再変換できるのは次の文字列だけ:
 * - この IME で最近確定した文字列 (履歴の 1 回の確定の中の、続いた文節をつないだもの)
 * - ひらがな・カタカナだけの文字列 (読みはそのひらがな)
 *
 * 履歴はメモリの中だけに持ち、保存しない。Android に依存しない (単体テストできる)。
 */
class Reconversion(private val maxCommits: Int = MAX_COMMITS) {

    /** 文節 1 つの読みと表記 */
    data class Piece(val reading: String, val surface: String)

    private val commits = ArrayDeque<List<Piece>>()

    val size: Int get() = commits.size

    /** 確定した文節を履歴に足す (空の文節は除く) */
    fun record(pieces: List<Piece>) {
        val p = pieces.filter { it.reading.isNotEmpty() && it.surface.isNotEmpty() }
        if (p.isEmpty()) return
        commits.addLast(p)
        while (commits.size > maxCommits) commits.removeFirst()
    }

    /** いちばん新しい確定を履歴から除く (確定を取り消したとき) */
    fun removeLast() {
        commits.removeLastOrNull()
    }

    fun clear() = commits.clear()

    /**
     * 選んだ文字列 [text] の読み。履歴の確定の中に、続いた文節の表記をつなぐと [text] になるものがあれば
     * その読みをつないだもの (新しい確定から探す)。無ければ、かなだけの文字列ならそのひらがな。どちらでもなければ null
     */
    fun readingOf(text: String): String? {
        if (text.isEmpty()) return null
        for (c in commits.reversed()) {
            for (i in c.indices) {
                val surface = StringBuilder()
                val reading = StringBuilder()
                for (j in i until c.size) {
                    surface.append(c[j].surface)
                    reading.append(c[j].reading)
                    if (surface.length >= text.length) break
                }
                if (surface.toString() == text) return reading.toString()
            }
        }
        return kanaReading(text)
    }

    /**
     * カーソルの前の文 [before] が、いちばん新しい確定の表記で終わっていれば、その表記と読み (選ばずに再変換するとき)。
     * 終わっていなければ null
     */
    fun lastBefore(before: String): Piece? {
        val c = commits.lastOrNull() ?: return null
        val surface = c.joinToString("") { it.surface }
        return if (before.endsWith(surface)) Piece(c.joinToString("") { it.reading }, surface) else null
    }

    /**
     * いちばん新しい確定が括弧の対 ([BracketPairs]) で、カーソルがその間 (前が [before]、後ろが [after]) にあれば、
     * その表記と読み。そうでなければ null
     */
    fun lastAround(before: String, after: String): Piece? {
        val c = commits.lastOrNull() ?: return null
        val surface = c.joinToString("") { it.surface }
        return if (BracketPairs.isInside(surface, before, after)) Piece(c.joinToString("") { it.reading }, surface) else null
    }

    companion object {
        const val MAX_COMMITS = 20

        /** ひらがな・カタカナ (ァ〜ヶ)・長音だけの文字列なら、カタカナをひらがなにしたもの。そうでなければ null */
        fun kanaReading(text: String): String? {
            if (text.isEmpty()) return null
            val sb = StringBuilder(text.length)
            for (ch in text) {
                sb.append(
                    when (ch) {
                        in 'ぁ'..'ゖ', 'ー' -> ch
                        in 'ァ'..'ヶ' -> ch - 0x60
                        else -> return null
                    }
                )
            }
            return sb.toString()
        }
    }
}
