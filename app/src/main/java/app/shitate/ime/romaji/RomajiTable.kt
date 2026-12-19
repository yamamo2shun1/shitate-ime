package app.shitate.ime.romaji

/**
 * ローマ字テーブル。1 行 1 項目の TSV (Google 日本語入力のローマ字テーブルと同じ形):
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

    /** 読めなかった行 (「3 行目: 理由: 行の中身」)。読めなかった行は表に入れない */
    var errors: List<String> = emptyList()
        private set

    /** input にぴったり合う項目 */
    fun exact(input: String): Entry? = entries[input]

    /** input より長い項目で、input で始まるものがあるか (まだ続きを待つべきか) */
    fun isPrefix(input: String): Boolean = input in prefixes

    /** この表の後ろに other の項目を足した表 (同じ入力は other が勝つ) */
    fun overriddenBy(other: RomajiTable): RomajiTable =
        RomajiTable(entries + other.entries).also { it.errors = errors + other.errors }

    companion object {
        fun parse(tsv: String): RomajiTable {
            val map = LinkedHashMap<String, Entry>()
            val errors = ArrayList<String>()
            tsv.lineSequence().forEachIndexed { index, raw ->
                val line = raw.trimEnd('\r')
                if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
                val cols = line.split('\t')
                val pending = cols.getOrElse(2) { "" }
                val problem = when {
                    cols.size < 2 -> "タブ (TAB) で区切った「入力」と「出力」がありません"
                    cols.size > 3 -> "列が多すぎます (入力・出力・次の入力に残す文字の 3 つまで)"
                    cols[0].isEmpty() -> "入力が空です"
                    // 出力も残す文字もない項目、残す文字が入力と同じ項目は、入力が進まず止まらなくなるので入れない
                    cols[1].isEmpty() && pending.isEmpty() -> "出力も次の入力に残す文字も空です"
                    pending == cols[0] -> "次の入力に残す文字が入力と同じです (入力が進みません)"
                    else -> null
                }
                if (problem != null) {
                    errors.add("${index + 1} 行目: $problem: $line")
                } else {
                    map[cols[0]] = Entry(cols[0], cols[1], pending)
                }
            }
            return RomajiTable(map).also { it.errors = errors }
        }
    }
}
