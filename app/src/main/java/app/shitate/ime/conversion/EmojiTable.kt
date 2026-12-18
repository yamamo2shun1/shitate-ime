package app.shitate.ime.conversion

/**
 * 読みから引く絵文字・顔文字の表 (assets/emoji_table.tsv。shunti IME の Android 版の表から tools/gen_emoji_table.ps1 で作る)。
 * 変換の候補の後ろに、読みがちょうど一致した分を足す ([Conversion])。
 *
 * 形: 1 行に「読み TAB 候補 TAB 候補 …」。# で始まる行と空行は読み飛ばす。Android に依存しない。
 */
class EmojiTable private constructor(private val map: Map<String, List<String>>) {

    /** 読みがちょうど一致する絵文字・顔文字 (無ければ空) */
    fun lookup(reading: String): List<String> = map[reading].orEmpty()

    val size: Int get() = map.size

    companion object {
        val EMPTY = EmojiTable(emptyMap())

        fun parse(text: String): EmojiTable {
            val map = LinkedHashMap<String, List<String>>()
            for (raw in text.lineSequence()) {
                val line = raw.trimEnd('\r')
                if (line.isEmpty() || line.startsWith("#")) continue
                val cols = line.split('\t')
                val reading = cols[0]
                val items = cols.drop(1).filter { it.isNotEmpty() }
                if (reading.isEmpty() || items.isEmpty()) continue
                map[reading] = (map[reading].orEmpty() + items).distinct()
            }
            return EmojiTable(map)
        }
    }
}
