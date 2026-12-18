package app.shitate.ime.keyboard

/**
 * 画面のキーボードの配置と、記号・絵文字の一覧 (assets/keyboard_layout.tsv。tools/gen_keyboard_layout.ps1 で作る)。
 *
 * - [flick]: 12 キーのフリックの面 (かな・英字・数字)。どれも 3 列 × 4 段の 12 キー
 * - [symbols] / [emoji]: 見出しと、段ごとの字の一覧のページ
 * - [recentSymbols]: 最近使った記号の初め (まだ使っていないとき)
 *
 * Android に依存しない (単体テストで確かめる)。
 */
class KeyboardLayout private constructor(
    val flick: Map<String, List<FlickKey>>,
    val symbols: List<Page>,
    val emoji: List<Page>,
    val recentSymbols: List<String>,
) {
    /** 12 キーの 1 つ。向きの無いところは null。[special] は特別なキー (dakuten・punct・case・symbol) */
    class FlickKey(val center: String, val left: String?, val up: String?, val right: String?, val down: String?, val special: String?) {
        /** その向きの字 (無い向きは null) */
        fun at(dir: FlickDirection): String? = when (dir) {
            FlickDirection.CENTER -> center
            FlickDirection.LEFT -> left
            FlickDirection.UP -> up
            FlickDirection.RIGHT -> right
            FlickDirection.DOWN -> down
        }
    }

    /** 一覧のページ: 見出し (タブに出す字) と、段ごとの字 */
    class Page(val title: String, val rows: List<List<String>>) {
        val items: List<String> get() = rows.flatten()
    }

    companion object {
        /** assets の中の配置のファイル */
        const val ASSET = "keyboard_layout.tsv"

        const val KANA = "kana"
        const val ALPHA = "alpha"
        const val NUMBER = "number"

        /** 1 つの面のキーの数 (3 列 × 4 段) */
        const val KEYS = 12

        val EMPTY = KeyboardLayout(emptyMap(), emptyList(), emptyList(), emptyList())

        fun parse(text: String): KeyboardLayout {
            val flick = LinkedHashMap<String, MutableList<FlickKey>>()
            val symbols = ArrayList<Page>()
            val emoji = ArrayList<Page>()
            var recent = emptyList<String>()
            var face: MutableList<FlickKey>? = null
            var rows: MutableList<List<String>>? = null
            var pages: MutableList<Page>? = null
            var title = ""

            fun closePage() {
                val r = rows ?: return
                pages?.add(Page(title, r.toList()))
                rows = null
            }

            for (raw in text.lineSequence()) {
                val line = raw.trimEnd('\r')
                if (line.isEmpty() || line.startsWith("#")) continue
                val cols = line.split('\t')
                when (cols[0]) {
                    "flick" -> {
                        closePage()
                        face = ArrayList<FlickKey>().also { flick[cols.getOrElse(1) { "" }] = it }
                    }
                    "key" -> {
                        val f = face ?: continue
                        fun col(i: Int) = cols.getOrNull(i)?.takeIf { it.isNotEmpty() }
                        val center = col(1) ?: continue
                        f.add(FlickKey(center, col(2), col(3), col(4), col(5), col(6)))
                    }
                    "symbols", "emoji" -> {
                        closePage()
                        face = null
                        pages = if (cols[0] == "symbols") symbols else emoji
                        title = cols.getOrElse(1) { "" }
                        rows = ArrayList()
                    }
                    "row" -> rows?.add(cols.drop(1).filter { it.isNotEmpty() })
                    "recent" -> recent = cols.drop(1).filter { it.isNotEmpty() }
                }
            }
            closePage()
            // 12 キーそろっていない面は使わない (配置が崩れるため)
            val faces = flick.filterValues { it.size == KEYS }.mapValues { it.value.toList() }
            return KeyboardLayout(faces, symbols, emoji, recent)
        }
    }
}

/** フリックの向き (動かさずに離したら CENTER) */
enum class FlickDirection { CENTER, LEFT, UP, RIGHT, DOWN;

    companion object {
        /**
         * 押したところから離したところまでの動き ([dx], [dy]、下が正) から向きを決める。
         * [threshold] より短ければ CENTER。縦横の大きい方の向きにする
         */
        fun of(dx: Float, dy: Float, threshold: Float): FlickDirection {
            if (dx * dx + dy * dy < threshold * threshold) return CENTER
            return if (kotlin.math.abs(dx) >= kotlin.math.abs(dy)) {
                if (dx < 0) LEFT else RIGHT
            } else {
                if (dy < 0) UP else DOWN
            }
        }
    }
}
