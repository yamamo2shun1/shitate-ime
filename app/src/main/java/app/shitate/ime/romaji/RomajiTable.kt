package app.shitate.ime.romaji

/**
 * ローマ字表。1 行 1 項目の TSV (Google 日本語入力のローマ字テーブルと同じ形):
 *
 *     入力 <TAB> 出力 [<TAB> 次の入力に残す文字]
 *
 * 例: `kk	っ	k` は「kk」で「っ」を出し、「k」を次の入力の頭に残す (kka → っか)。
 * `#` で始まる行と空行は読み飛ばす。同じ入力が複数あれば後の行が勝つ (既定の表の後ろに足して上書きできる)。
 */
class RomajiTable private constructor(private val entries: Map<String, Entry>) {

    data class Entry(val input: String, val output: String, val pending: String)

    /** 入力の途中 (より長い項目の頭) になっている文字列 */
    private val prefixes: Set<String> = buildSet {
        for (input in entries.keys) {
            for (i in 1 until input.length) add(input.substring(0, i))
        }
    }

    val size: Int get() = entries.size

    /** input にぴったり合う項目 */
    fun exact(input: String): Entry? = entries[input]

    /** input より長い項目で、input で始まるものがあるか (まだ続きを待つべきか) */
    fun isPrefix(input: String): Boolean = input in prefixes

    /** この表の後ろに other の項目を足した表 (同じ入力は other が勝つ) */
    fun overriddenBy(other: RomajiTable): RomajiTable = RomajiTable(entries + other.entries)

    companion object {
        fun parse(tsv: String): RomajiTable {
            val map = LinkedHashMap<String, Entry>()
            for (raw in tsv.lineSequence()) {
                val line = raw.trimEnd('\r')
                if (line.isEmpty() || line.startsWith("#")) continue
                val cols = line.split('\t')
                if (cols.size < 2 || cols[0].isEmpty()) continue
                val pending = cols.getOrElse(2) { "" }
                // 出力も残す文字もない項目、残す文字が入力と同じ項目は、入力が進まず止まらなくなるので入れない
                if (cols[1].isEmpty() && pending.isEmpty()) continue
                if (pending == cols[0]) continue
                map[cols[0]] = Entry(cols[0], cols[1], pending)
            }
            return RomajiTable(map)
        }
    }
}
