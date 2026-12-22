package app.shitate.ime.keyboard

/**
 * 押していないキーに添える上下左右の字の選び方 (かな・英字・数字の面ごとに選ぶ): 出さない・記号と数字だけ・すべて。
 * 押したキーの十字には、どれを選んでも全部の字を出す
 */
enum class KeyLabels {
    NONE,
    SYMBOLS,
    ALL;

    /** 文字のキー [key] の [dir] の向きに添える字 (添えないなら null)。「゛゜小」と「a/A」は字を入れるキーではないので、いつも null */
    fun side(key: KeyboardLayout.FlickKey, dir: FlickDirection): String? = when {
        dir == FlickDirection.CENTER || key.special == "dakuten" || key.special == "case" -> null
        this == ALL -> key.at(dir)
        this == SYMBOLS -> key.at(dir)?.takeIf(::isSymbol)
        else -> null
    }

    /** [key] に、添えない字があるか (英字の面では、真ん中に「abc」とまとめて出す) */
    fun hidesAny(key: KeyboardLayout.FlickKey): Boolean =
        FlickDirection.entries.any { it != FlickDirection.CENTER && key.at(it) != null && side(key, it) == null }

    companion object {
        /** [face] の面で選べるもの。数字の面は周りの字のほとんどが記号で、「記号と数字だけ」は「すべて」とほぼ同じなので選べない */
        fun options(face: String): List<KeyLabels> = if (face == KeyboardLayout.NUMBER) listOf(NONE, ALL) else entries

        /** 記号か数字か (かな・英字・漢字でないもの)。長音の「ー」は Unicode では字だが、記号とみなす */
        fun isSymbol(s: String): Boolean = s.codePoints().noneMatch { Character.isLetter(it) && it != 'ー'.code }
    }
}
