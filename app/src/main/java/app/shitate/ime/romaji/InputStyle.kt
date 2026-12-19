package app.shitate.ime.romaji

/**
 * かな入力で打つ句読点・数字・記号・スペースの形 (設定の「句読点・記号・スペース」で選ぶ)。
 *
 * - [punctuation]: ローマ字テーブルが出す「、」「。」を、選んだ組の字にする
 * - [fullWidthDigits] / [fullWidthSymbols]: ローマ字テーブルに無い数字・記号を全角にする (表にある ! ? などは表のとおり)。
 *   数字に続けて打った , . は句読点にせず、数字と同じ幅の , . (全角なら ，．) にする ([numberSeparator])
 * - [fullWidthSpace]: 入力前の Space で全角のスペースを入れる (Shift+Space はその反対)
 *
 * Android に依存しない (単体テストできる)。
 */
data class InputStyle(
    val punctuation: Punctuation = Punctuation.TOUTEN_KUTEN,
    val fullWidthDigits: Boolean = false,
    val fullWidthSymbols: Boolean = false,
    val fullWidthSpace: Boolean = false,
) {
    /** 句読点の組。[key] は保存に使う名前 */
    enum class Punctuation(val key: String, val comma: Char, val period: Char) {
        TOUTEN_KUTEN("touten_kuten", '、', '。'),
        COMMA_PERIOD("comma_period", '，', '．'),
        TOUTEN_PERIOD("touten_period", '、', '．'),
        COMMA_KUTEN("comma_kuten", '，', '。');

        /** 画面に出す名前 (「、。」など) */
        val label: String get() = "$comma$period"

        companion object {
            fun fromKey(key: String?): Punctuation = entries.firstOrNull { it.key == key } ?: TOUTEN_KUTEN
        }
    }

    /** ローマ字テーブルが出した文字列の「、」「。」を、選んだ句読点にする */
    fun punctuate(output: String): String {
        if (punctuation == Punctuation.TOUTEN_KUTEN) return output
        return output.map {
            when (it) {
                '、' -> punctuation.comma
                '。' -> punctuation.period
                else -> it
            }
        }.joinToString("")
    }

    /** ローマ字テーブルに無い 1 字の形: 数字・記号 (英字以外の ASCII) を、選んでいれば全角にする */
    fun literal(c: Char): Char = when {
        c in '0'..'9' -> if (fullWidthDigits) toFullWidth(c) else c
        c in '!'..'~' && !c.isLetter() -> if (fullWidthSymbols) toFullWidth(c) else c
        else -> c
    }

    /** 数字の直後に打った , . の形 (数字が全角なら ，．、半角なら , .)。それ以外のキーは null */
    fun numberSeparator(c: Char): Char? = when (c) {
        ',', '.' -> if (fullWidthDigits) toFullWidth(c) else c
        else -> null
    }

    /** 入力前に Space で入れるスペース (Shift なら反対の幅) */
    fun space(shift: Boolean): String = if (fullWidthSpace != shift) FULL_SPACE else " "

    companion object {
        const val FULL_SPACE = "\u3000"

        /** ASCII の ! 〜 ~ を全角 (！〜～) にする */
        private fun toFullWidth(c: Char): Char = c + 0xFEE0
    }
}
