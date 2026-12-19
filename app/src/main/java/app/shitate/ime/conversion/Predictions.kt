package app.shitate.ime.conversion

/**
 * 入力中の予測の候補: 読み ([prefix]) で始まる辞書の語と、いま選んでいる候補。
 *
 * 選んでいない (index = -1) ときは読みのまま。[next] / [prev] で選び、読みのまま (-1) を挟んで一周する。
 * Android に依存しない (単体テストで確かめる)。
 */
class Predictions private constructor(val prefix: String, val items: List<String>) {

    /** 選んでいる候補の番号。-1 = 選んでいない */
    var index: Int = -1
        private set

    /** 選んでいる候補 (選んでいなければ null) */
    val selected: String? get() = items.getOrNull(index)

    val isEmpty: Boolean get() = items.isEmpty()

    /** 次の候補を選ぶ (最後の次は読みのまま、その次は最初) */
    fun next() {
        if (items.isEmpty()) return
        index = if (index >= items.lastIndex) -1 else index + 1
    }

    /** 前の候補を選ぶ (読みのままの前は最後) */
    fun prev() {
        if (items.isEmpty()) return
        index = if (index < 0) items.lastIndex else index - 1
    }

    fun select(i: Int) {
        if (i in items.indices) index = i
    }

    /** [surface] を除いた予測 (選んでいた候補が残っていれば選んだまま) */
    fun without(surface: String): Predictions {
        val p = Predictions(prefix, items.filter { it != surface })
        selected?.let { s -> p.index = p.items.indexOf(s) }
        return p
    }

    /** 選ぶのをやめて読みのままに戻す */
    fun clearSelection() {
        index = -1
    }

    companion object {
        val EMPTY = Predictions("", emptyList())

        /** 予測を引く読みの最短の字数 (1 字だと候補が多すぎて当たらない) */
        const val MIN_PREFIX = 2

        /** エンジンの予測 (良い順) から作る。空・読みと同じもの・重なりは除く */
        fun build(prefix: String, engineItems: List<String>, max: Int = 9): Predictions {
            val list = LinkedHashSet<String>()
            for (s in engineItems) {
                if (list.size >= max) break
                if (s.isNotEmpty() && s != prefix) list.add(s)
            }
            return Predictions(prefix, list.toList())
        }
    }
}
