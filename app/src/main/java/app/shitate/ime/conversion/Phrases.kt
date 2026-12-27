package app.shitate.ime.conversion

/** 文節 1 つ (読みと表記) */
data class Phrase(val reading: String, val surface: String) {
    /**
     * 頭の語 (自立語。接頭詞がつけばそれも) の読みと表記の長さ。後ろが付属語 (助詞・助動詞など)。
     * 付属語が無い・分からないときは全体。学習で、付属語が違う文節にも頭の語の表記を当てるのに使う
     * (比べるとき (equals) には入れない)
     */
    var headReading: Int = reading.length
        private set
    var headSurface: Int = surface.length
        private set

    /** 頭の語の読み・表記の長さを決める。長さが合わなければ全体のまま */
    fun withHead(headReading: Int, headSurface: Int): Phrase {
        if (headReading in 1..reading.length && headSurface in 1..surface.length) {
            this.headReading = headReading
            this.headSurface = headSurface
        }
        return this
    }

    /** エンジンが変換した表記か (変換できず、読みを代わりに入れたものは false。比べるとき (equals) には入れない) */
    var converted: Boolean = true
        private set

    /** エンジンが変換できず、読みを代わりに入れた印を付ける */
    fun asFallback(): Phrase {
        converted = false
        return this
    }

    /** 付属語の表記 (無ければ空) */
    val tail: String get() = surface.substring(headSurface)
}

/**
 * エンジンの 1 位の候補の語を文節 (自立語 + 付属語) にまとめる。
 * shunti の PC 版 (desktop/core/converter.cpp の group_phrases) と同じ決め方。Android に依存しない (単体テストで確かめる)。
 */
object Phrases {

    /** 1 位の候補の語 1 つ。lid / rid = 品詞の左右 ID (分からなければ -1) */
    data class Word(val reading: String, val surface: String, val lid: Int, val rid: Int)

    /**
     * 変換の結果 (1 位の表記と語の区切り・品詞) から語の並びを作る。区切りが読み・表記と合わなければ null
     * @param ends 語ごとの読みの終わり
     * @param lens 語ごとの表記の長さ
     */
    fun words(reading: String, top: String, ends: IntArray, lens: IntArray, lids: IntArray, rids: IntArray): List<Word>? {
        if (ends.isEmpty() || ends.size != lens.size) return null
        val out = ArrayList<Word>(ends.size)
        var r0 = 0
        var s0 = 0
        for (i in ends.indices) {
            val r1 = ends[i]
            val s1 = s0 + lens[i]
            if (r1 < r0 || r1 > reading.length || s1 > top.length) return null
            out.add(Word(reading.substring(r0, r1), top.substring(s0, s1), lids.getOrElse(i) { -1 }, rids.getOrElse(i) { -1 }))
            r0 = r1
            s0 = s1
        }
        return if (r0 == reading.length && s0 == top.length) out else null
    }

    /**
     * 語を文節にまとめる。付属語 (助詞・助動詞など) と句読点は前の文節につけ、接頭詞の後ろの語は接頭詞と同じ文節にする。
     * @param posClass 品詞 ID の文節の分類 ('1' 付属語・'2' 接頭・'3' サ変接続の名詞・'4' サ変の動詞・'0' 自立語)
     */
    fun group(words: List<Word>, posClass: (Int) -> Char): List<Phrase> {
        val readings = ArrayList<StringBuilder>()
        val surfaces = ArrayList<StringBuilder>()
        val headReadings = ArrayList<Int>()   // 文節の頭の語の読みの長さ (付属語の前まで)
        val headSurfaces = ArrayList<Int>()
        var inTail = false   // いまの文節の付属語の部分に入った
        words.forEachIndexed { i, w ->
            var attach = false
            var head = false
            if (i > 0) {
                val p = words[i - 1]
                attach = posClass(w.lid) == '1' || isPunct(w.surface) || (posClass(w.lid) == '4' && posClass(p.rid) == '3')
                head = !attach && (posClass(p.rid) == '2' || (isPass(p) && isPass(w))) && !inTail
            }
            if ((attach || head) && readings.isNotEmpty()) {
                readings.last().append(w.reading)
                surfaces.last().append(w.surface)
                if (head) {
                    headReadings[headReadings.lastIndex] += w.reading.length
                    headSurfaces[headSurfaces.lastIndex] += w.surface.length
                } else {
                    inTail = true
                }
            } else {
                readings.add(StringBuilder(w.reading))
                surfaces.add(StringBuilder(w.surface))
                headReadings.add(w.reading.length)
                headSurfaces.add(w.surface.length)
                inTail = false
            }
        }
        return readings.indices.map {
            Phrase(readings[it].toString(), surfaces[it].toString()).withHead(headReadings[it], headSurfaces[it])
        }
    }

    /** 品詞の表から分類を引く関数を作る (表の外・-1 は自立語) */
    fun classOf(table: String): (Int) -> Char = { id -> if (id < 0) '0' else table.getOrElse(id) { '0' } }

    private fun isPunct(s: String): Boolean = s.isNotEmpty() && s.all { it in "、。，．！？!?…‥・,." }

    /** 読みのまま通した語 (英字・数字など。読みと表記が同じで、ひらがなではない) */
    private fun isPass(w: Word): Boolean =
        w.reading.isNotEmpty() && w.reading == w.surface && !isReadingChar(w.reading[0])

    private fun isReadingChar(c: Char): Boolean = c in 'ぁ'..'ゖ' || c == 'ー' || c == 'ゔ'
}
