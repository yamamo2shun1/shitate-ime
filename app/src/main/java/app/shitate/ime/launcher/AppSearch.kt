package app.shitate.ime.launcher

import app.shitate.ime.romaji.RomajiComposer
import app.shitate.ime.romaji.RomajiTable
import java.text.Normalizer
import java.util.Locale

/**
 * ランチャーで、打ったキーからアプリを探す決まり。
 *
 * かな入力・直接入力のどちらで開いても同じに探せるよう、打ったキーを英字の名前 (chr → Chrome) と、
 * ローマ字にした読み (kamera → カメラ) の両方で比べる。漢字などの名前は、読みから変換エンジンで引いた語 (せってい → 設定) で比べる。
 * Android に依存しない (単体テストで確かめる)。
 */
object AppSearch {

    /** 打ったキー [typed] と、その読み */
    class Query(typed: String, table: RomajiTable) {
        val typed: String = typed.lowercase(Locale.ROOT)

        /** 画面に出す読み (かな + まだかなになっていないキー) */
        val display: String

        /** かなになった部分。英字が混ざる (ローマ字として読めない) ときは空 */
        val kana: String

        /** 打ちかけのキーがあるか (kam の m)。あれば、読みは名前の先頭だけと比べる */
        val partial: Boolean

        /** エンジンで語を引く読み。最後の n は「ん」にする。短すぎる・読めないときは空 */
        val reading: String

        init {
            val c = RomajiComposer(table)
            this.typed.forEach { c.input(it) }
            display = c.display
            kana = c.kana.takeIf(::isReading).orEmpty()
            partial = c.pending.isNotEmpty()
            c.flushPending()
            reading = (c.kana.takeIf(::isReading) ?: kana).takeIf { it.length >= MIN_READING }.orEmpty()
        }
    }

    /**
     * [items] から [query] に合うものを、よく合う順に返す (同じくらい合うものは元の順)。何も打っていなければ全部。
     * [words] は、読みからエンジンで引いた語
     */
    fun <T> search(items: List<T>, query: Query, words: List<String>, label: (T) -> String): List<T> {
        if (query.typed.isEmpty()) return items
        val typed = normalize(query.typed)
        val kana = normalize(query.kana)
        val found = words.filter(::usable).map(::normalize)
        return items.mapNotNull { item -> rank(normalize(label(item)), typed, kana, query.partial, found)?.let { it to item } }
            .sortedBy { it.first }
            .map { it.second }
    }

    /** 合い方 (小さいほどよく合う)。合わなければ null */
    private fun rank(name: String, typed: String, kana: String, partial: Boolean, words: List<String>): Int? {
        val joined = name.filterNot { it.isWhitespace() }
        return when {
            joined.startsWith(typed) || (kana.isNotEmpty() && joined.startsWith(kana)) -> 0
            name.split(SEPARATORS).any { it.startsWith(typed) || (kana.isNotEmpty() && it.startsWith(kana)) } -> 1
            words.any { joined.startsWith(it) } -> 2
            joined.contains(typed) || (kana.isNotEmpty() && !partial && joined.contains(kana)) -> 3
            words.any { w -> w.any(::isKanji) && joined.contains(w) } -> 4
            else -> null
        }
    }

    /** 名前と比べる語: 漢字のある語と、3 字以上の英字の語 (かなの語は、読みで比べているので要らない) */
    private fun usable(word: String): Boolean = word.any(::isKanji) || (word.length >= 3 && word.all { it in 'a'..'z' || it in 'A'..'Z' })

    private fun isKanji(c: Char): Boolean = c in '一'..'鿿' || c == '々'

    private fun isReading(text: String): Boolean = text.isNotEmpty() && text.all { it in 'ぁ'..'ゖ' || it == 'ー' }

    /** 全角・半角、大文字・小文字、カタカナ・ひらがなの違いを無くす */
    private fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
            .map { if (it in 'ァ'..'ヶ') it - ('ァ' - 'ぁ') else it }.joinToString("")

    /** エンジンで語を引く読みの最短の字数 */
    private const val MIN_READING = 2

    private val SEPARATORS = Regex("[^\\p{L}\\p{N}ー]+")
}
