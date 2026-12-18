package app.shitate.ime.conversion

/**
 * 変換中の状態: 読みと候補の並び、いま選んでいる候補。
 *
 * 候補の並びは [build] で作る (エンジンの候補の後ろに、ひらがな・カタカナを足す)。
 * Android に依存しない (単体テストで確かめる)。
 */
class Conversion private constructor(val reading: String, val candidates: List<String>) {

    var index: Int = 0
        private set

    val current: String get() = candidates[index]

    fun next() {
        index = (index + 1) % candidates.size
    }

    fun prev() {
        index = (index - 1 + candidates.size) % candidates.size
    }

    fun select(i: Int) {
        if (i in candidates.indices) index = i
    }

    companion object {
        /**
         * エンジンの候補 (良い順) から変換の状態を作る。エンジンが候補を返さなくても、
         * ひらがな・カタカナの候補は必ず入るので、候補が空になることはない。
         */
        fun build(reading: String, engineCandidates: List<String>): Conversion {
            val list = LinkedHashSet<String>()
            engineCandidates.filterTo(list) { it.isNotEmpty() }
            list.add(reading)
            list.add(toKatakana(reading))
            return Conversion(reading, list.toList())
        }

        /** ひらがなをカタカナにする (ぁ〜ゖ・ゝゞ。それ以外の字はそのまま) */
        fun toKatakana(s: String): String = buildString(s.length) {
            for (c in s) {
                append(
                    when (c) {
                        in 'ぁ'..'ゖ' -> c + 0x60
                        'ゝ', 'ゞ' -> c + 0x60
                        else -> c
                    }
                )
            }
        }
    }
}
