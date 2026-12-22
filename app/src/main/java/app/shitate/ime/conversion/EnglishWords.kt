package app.shitate.ime.conversion

/**
 * 英単語の予測に使う一覧 (assets/english_words.tsv、wordfreq の上位の英単語と頻度)。
 * 打った字で始まる単語を、よく使う順に返す ([complete])。大文字・小文字は区別せずに引き、
 * 打った字の大文字に合わせて形を直す ([applyCase])。Android に依存しない。
 */
class EnglishWords private constructor(
    /** 小文字にした単語 (辞書順) */
    private val keys: Array<String>,
    /** 単語 (一覧のとおりの形。I'm など) */
    private val words: Array<String>,
    private val freqs: IntArray,
) {
    val size: Int get() = keys.size

    /** 小文字で [prefix] で始まり、それより長い単語を、よく使う順に最大 [max] 個 */
    fun complete(prefix: String, max: Int): List<String> {
        if (prefix.isEmpty() || max <= 0) return emptyList()
        val p = prefix.lowercase()
        var i = lowerBound(p)
        val hits = ArrayList<Int>()
        while (i < keys.size && keys[i].startsWith(p)) {
            if (keys[i].length > p.length) hits.add(i)
            i++
        }
        return hits.sortedByDescending { freqs[it] }.take(max).map { words[it] }
    }

    private fun lowerBound(p: String): Int {
        var lo = 0
        var hi = keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[mid] < p) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        val EMPTY = EnglishWords(emptyArray(), emptyArray(), IntArray(0))

        /** 「単語 TAB 頻度」の行を読む。# の行・読めない行は飛ばす */
        fun parse(text: String): EnglishWords {
            val list = ArrayList<Triple<String, String, Int>>()
            for (line in text.lineSequence()) {
                if (line.isEmpty() || line.startsWith("#")) continue
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val word = line.substring(0, tab)
                val freq = line.substring(tab + 1).trim().toIntOrNull() ?: continue
                list.add(Triple(word.lowercase(), word, freq))
            }
            list.sortBy { it.first }
            return EnglishWords(
                Array(list.size) { list[it].first },
                Array(list.size) { list[it].second },
                IntArray(list.size) { list[it].third },
            )
        }

        /**
         * 打った字 [typed] の大文字に合わせて [word] の形を直す: 全部大文字 (2 字以上) なら全部大文字、
         * 頭が大文字なら頭を大文字、それ以外は [word] のまま (覚えた Google などの大文字は残す)
         */
        fun applyCase(typed: String, word: String): String = when {
            typed.length >= 2 && typed.none { it.isLowerCase() } && typed.any { it.isUpperCase() } -> word.uppercase()
            typed.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.uppercaseChar() }
            else -> word
        }

        /**
         * 打った字 [typed] の大文字の形: 頭だけ大文字、全部大文字の順。[typed] と同じ形と重なりは除く
         * (goo → Goo・GOO、Goo → GOO、a → A)
         */
        fun caseForms(typed: String): List<String> =
            listOf(typed.lowercase().replaceFirstChar { it.uppercaseChar() }, typed.uppercase())
                .filter { it != typed }
                .distinct()

        /** [word] の最後の字の大文字・小文字を替えたもの (最後の字が英字でなければ null) */
        fun toggleLastCase(word: CharSequence): String? {
            val last = word.lastOrNull() ?: return null
            val swapped = when (last) {
                in 'a'..'z' -> last.uppercaseChar()
                in 'A'..'Z' -> last.lowercaseChar()
                else -> return null
            }
            return word.substring(0, word.length - 1) + swapped
        }

        /**
         * カーソルの前の文 [before] の終わりにある打ちかけの英単語 (英字と語の途中のアポストロフィ)。
         * 無いとき・前が英字でない字にくっついているとき (3rd、日本語abc、snake_case) は null
         */
        fun trailingWord(before: CharSequence): String? {
            var i = before.length
            while (i > 0 && isWordChar(before[i - 1], inWord = true)) i--
            // 頭のアポストロフィ ('quote の ') は語に入れない
            while (i < before.length && before[i] == '\'') i++
            if (i == before.length) return null
            if (i > 0 && (before[i - 1].isLetterOrDigit() || before[i - 1] == '_')) return null
            return before.substring(i)
        }

        /** 英単語として打ち続けられる字か (英字と、語の途中のアポストロフィ) */
        fun isWordChar(c: Char, inWord: Boolean): Boolean = c in 'a'..'z' || c in 'A'..'Z' || (inWord && c == '\'')

        /** 学習で英単語を覚えるときの読みの頭 (日本語の読みと分ける) */
        const val LEARNING_PREFIX = "en:"
    }
}
