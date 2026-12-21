package app.shitate.ime.conversion

/**
 * 対になった括弧 (「」（）など、開きと閉じの 1 字ずつ)。確定したときに、カーソルを間に置くかを決めるのに使う。
 * 変換エンジンが「かっこ」で出す対と、記号の一覧にある同じ仲間の対。
 * 開きと閉じが同じ字の "" や '' は入れない。Android に依存しない (単体テストできる)。
 */
object BracketPairs {
    private val PAIRS = setOf(
        "()", "[]", "{}", "<>", "（）", "［］", "｛｝", "＜＞",
        "「」", "『』", "【】", "〔〕", "〈〉", "《》", "〖〗", "〘〙", "〚〛", "｟｠", "｢｣",
        "«»", "‹›", "‘’", "“”", "〝〟",
    )

    /** [text] の全体が、括弧の対 1 つだけか */
    fun isPair(text: String): Boolean = text in PAIRS

    /** [text] が括弧の対で、カーソルの前 [before] がその開き、後ろ [after] がその閉じか (カーソルが対の間にあるか) */
    fun isInside(text: String, before: String, after: String): Boolean =
        isPair(text) && before.endsWith(text[0]) && after.startsWith(text[1])
}
