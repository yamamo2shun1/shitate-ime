package app.shitate.ime.romaji

/**
 * 画面のキーボードの「゛゜小」キーで使う、かな 1 字の濁点・半濁点・小書きの付け外し。
 * 付けられない字には null を返す。付いている字に同じものを押すと外す (が → か)。Android に依存しない。
 */
object KanaVariants {
    private const val BASE = "かきくけこさしすせそたちつてとはひふへほうカキクケコサシスセソタチツテトハヒフヘホウ"
    private const val VOICED = "がぎぐげござじずぜぞだぢづでどばびぶべぼゔガギグゲゴザジズゼゾダヂヅデドバビブベボヴ"
    private const val HALF_BASE = "はひふへほハヒフヘホ"
    private const val SEMI = "ぱぴぷぺぽパピプペポ"
    private const val SMALL_BASE = "あいうえおつやゆよわかけアイウエオツヤユヨワカケ"
    private const val SMALL = "ぁぃぅぇぉっゃゅょゎゕゖァィゥェォッャュョヮヵヶ"

    /** 小書きでもめったに使わない字 (「゛゜小」で回すときは最後にする) */
    private const val RARE_SMALL = "ゕゖヵヶ"

    /** 濁点を付ける・外す (は行の半濁点の字なら濁点に、小書きの っ なら づ に) */
    fun dakuten(c: Char): Char? {
        VOICED.indexOf(c).takeIf { it >= 0 }?.let { return BASE[it] }
        SEMI.indexOf(c).takeIf { it >= 0 }?.let { return VOICED[BASE.indexOf(HALF_BASE[it])] }
        if (c == 'っ') return 'づ'
        if (c == 'ッ') return 'ヅ'
        return BASE.indexOf(c).takeIf { it >= 0 }?.let { VOICED[it] }
    }

    /** 半濁点を付ける・外す (は行だけ。濁点の字なら半濁点に) */
    fun handakuten(c: Char): Char? {
        SEMI.indexOf(c).takeIf { it >= 0 }?.let { return HALF_BASE[it] }
        val base = VOICED.indexOf(c).takeIf { it >= 0 }?.let { BASE[it] } ?: c
        return HALF_BASE.indexOf(base).takeIf { it >= 0 }?.let { SEMI[it] }
    }

    /** 小書きにする・戻す (濁点の付いた づ は小さい っ に) */
    fun small(c: Char): Char? {
        SMALL.indexOf(c).takeIf { it >= 0 }?.let { return SMALL_BASE[it] }
        if (c == 'づ') return 'っ'
        if (c == 'ヅ') return 'ッ'
        return SMALL_BASE.indexOf(c).takeIf { it >= 0 }?.let { SMALL[it] }
    }

    /**
     * 「゛゜小」を押すたびに、小書き → 濁点 → 半濁点 (は行) → 元の字 の順に変える (つ → っ → づ → つ)。
     * めったに使わない小さい ゕ・ゖ は最後にする (か → が → ゕ → か)。変えられない字は null
     */
    fun cycle(c: Char): Char? {
        val base = base(c)
        val small = small(base)
        val rare = small != null && small in RARE_SMALL
        val order = listOfNotNull(base, small.takeUnless { rare }, dakuten(base), handakuten(base), small.takeIf { rare }).distinct()
        if (order.size < 2) return null
        val i = order.indexOf(c)
        return order[(i + 1) % order.size]
    }

    /** 濁点・半濁点・小書きを外した字 */
    fun base(c: Char): Char {
        VOICED.indexOf(c).takeIf { it >= 0 }?.let { return BASE[it] }
        SEMI.indexOf(c).takeIf { it >= 0 }?.let { return HALF_BASE[it] }
        SMALL.indexOf(c).takeIf { it >= 0 }?.let { return SMALL_BASE[it] }
        return c
    }
}
