package app.shitate.ime.conversion

/**
 * 数字の文節に足す形と、全角・半角の数字の行き来。Android に依存しない (単体テストで確かめる)。
 *
 * 変換エンジンは半角の数字から カンマ (2,026)・漢数字 (二千二十六)・全角 (２０２６)・万の位 (1234万5678) を出す。
 * ここではエンジンに無い形を、数字だけの文節の候補の後ろに足す ([extras]):
 * - 数字だけ: 丸数字 (1〜50)、ローマ数字 (1〜12、大文字・小文字)、大字 (壱萬弐阡)
 * - 小数・カンマ付き (3.14、1,000): 全角 (３．１４、１，０００) と漢数字 (三・一四、千)
 *
 * エンジンは、小さい数の読み (いち・ご・じゅう など) の数字を候補の一番後ろに回すので、選べる位置に戻す ([liftTrailingDigits])。
 */
object NumberForms {
    private const val KANJI_DIGITS = "〇一二三四五六七八九"
    private const val DAIJI_DIGITS = "零壱弐参肆伍陸漆捌玖"

    /** 数字だけ・小数・カンマ付きの文節の、エンジンに無い形 (無ければ空)。全角の数字の読みも半角にして見る */
    fun extras(reading: String): List<String> {
        val h = toHalf(reading)
        if (!NUMERIC.matches(h)) return emptyList()
        val out = ArrayList<String>()
        if (h.any { it == '.' || it == ',' }) {
            out.add(toFull(h))
            val (intPart, frac) = h.replace(",", "").split('.').let { it[0] to it.getOrNull(1) }
            val n = intPart.toLongOrNull() ?: return out
            if (intPart.length > 16) return out
            out.add(if (frac == null) kanji(n) else kanji(n) + "・" + frac.map { KANJI_DIGITS[it - '0'] }.joinToString(""))
            if (reading != h) out.add(h)
            return out.distinct()
        }
        // 0 で始まる数 (0120 など) は番号として打ったものなので、数としての形は足さない
        if (h.length > 16 || (h.length > 1 && h[0] == '0')) return emptyList()
        val n = h.toLong()
        circled(n)?.let { out.add(it) }
        roman(n)?.let { out.add(it.first); out.add(it.second) }
        if (n > 0) out.add(daiji(n))
        return out
    }

    /**
     * エンジンの候補の一番後ろに続く、数字だけ (半角・全角) の表記を、まとめて [DIGITS_INDEX] + 1 番目に移す (数字どうしの順は変えない)。
     * 数字がそれより前にもある・後ろが数字で終わらない・ほかの候補が [DIGITS_INDEX] 個以下のときは、そのまま返す
     */
    fun liftTrailingDigits(candidates: List<String>): List<String> {
        val digits = candidates.takeLastWhile { isDigits(it) }
        val others = candidates.subList(0, candidates.size - digits.size)
        if (digits.isEmpty() || others.size <= DIGITS_INDEX) return candidates
        val head = others.subList(0, DIGITS_INDEX)
        if (head.any { isDigits(it) }) return candidates
        return head + digits + others.subList(DIGITS_INDEX, others.size)
    }

    private fun isDigits(s: String): Boolean = s.isNotEmpty() && s.all { it in '0'..'9' || it in '０'..'９' }

    /** 漢数字 (2026 → 二千二十六、10000 → 一万。十・百・千の前の一は付けない) */
    fun kanji(n: Long): String = positional(n, KANJI_DIGITS, listOf("", "十", "百", "千"), listOf("", "万", "億", "兆"), omitOne = true)

    /** 大字 (12000 → 壱萬弐阡、10 → 壱拾。書き換えを防ぐため、拾・佰・阡の前の壱も付ける) */
    fun daiji(n: Long): String = positional(n, DAIJI_DIGITS, listOf("", "拾", "佰", "阡"), listOf("", "萬", "億", "兆"), omitOne = false)

    private fun positional(n: Long, digits: String, small: List<String>, big: List<String>, omitOne: Boolean): String {
        if (n == 0L) return digits[0].toString()
        val sb = StringBuilder()
        var rest = n
        val groups = ArrayList<Int>()
        while (rest > 0) {
            groups.add((rest % 10000).toInt())
            rest /= 10000
        }
        for (g in groups.indices.reversed()) {
            val v = groups[g]
            if (v == 0) continue
            for (p in 3 downTo 0) {
                var d = v
                repeat(p) { d /= 10 }
                d %= 10
                if (d == 0) continue
                if (!(omitOne && d == 1 && p > 0)) sb.append(digits[d])
                sb.append(small[p])
            }
            sb.append(big[g])
        }
        return sb.toString()
    }

    /** 丸数字 (1〜50) */
    fun circled(n: Long): String? = when (n) {
        in 1L..20L -> (0x2460 + n - 1).toInt().toChar().toString()
        in 21L..35L -> (0x3251 + n - 21).toInt().toChar().toString()
        in 36L..50L -> (0x32B1 + n - 36).toInt().toChar().toString()
        else -> null
    }

    /** ローマ数字 (1〜12) の大文字と小文字 */
    fun roman(n: Long): Pair<String, String>? =
        if (n in 1L..12L) (0x2160 + n - 1).toInt().toChar().toString() to (0x2170 + n - 1).toInt().toChar().toString() else null

    /** 全角の数字があるか */
    fun hasFullDigits(s: String): Boolean = s.any { it in '０'..'９' }

    /** 全角の数字を半角にする。全角の数字の直後の ，．は , . にする (句読点の ，．はそのまま)。字の数は変わらない */
    fun toHalf(s: String): String = buildString(s.length) {
        for ((i, c) in s.withIndex()) {
            append(
                when {
                    c in '０'..'９' -> c - '０'.code + '0'.code
                    (c == '，' || c == '．') && i > 0 && s[i - 1] in '０'..'９' -> if (c == '，') ',' else '.'
                    else -> c
                }
            )
        }
    }

    /** 半角の数字を全角にする。数字にはさまれた , . も ，．にする (2,000.5 → ２，０００．５) */
    fun toFull(s: String): String = buildString(s.length) {
        for ((i, c) in s.withIndex()) {
            val between = i > 0 && i < s.lastIndex && s[i - 1] in '0'..'9' && s[i + 1] in '0'..'9'
            append(
                when {
                    c in '0'..'9' -> c - '0'.code + '０'.code
                    c == ',' && between -> '，'
                    c == '.' && between -> '．'
                    else -> c
                }
            )
        }
    }

    /** 後ろに回った数字を移す先 (0 から数える)。取得元の決め方の「数字だけの候補は 6 位から後ろ」に合わせる */
    private const val DIGITS_INDEX = 5

    private val NUMERIC = Regex("""[0-9]+(?:,[0-9]{3})*(?:\.[0-9]+)?""")
}

/**
 * 読みに全角の数字があるとき (数字を全角にする設定)、エンジンには半角にして渡し、候補の数字を全角に戻す変換の窓口。
 * 候補は、数字を全角にしたもの (エンジンの順) を先に、半角のままのものを後ろに並べる (２０００円・２，０００円・二千円・2000円)。
 * 全角の数字が無い読みは、そのまま [inner] に渡す。
 */
class FullWidthNumberConverter(private val inner: Conversion.Converter) : Conversion.Converter {
    override fun convertPhrases(left: String, reading: String, right: String, keys: String, spanEnd: IntArray): List<Phrase> {
        if (!NumberForms.hasFullDigits(reading)) return inner.convertPhrases(left, reading, right, keys, spanEnd)
        val phrases = inner.convertPhrases(left, NumberForms.toHalf(reading), right, keys, spanEnd)
        // 読みは字の数が変わらないので、文節の長さで元の読みに切り戻す (合わなければそのまま返し、呼ぶ側で読みのままにする)
        if (phrases.sumOf { it.reading.length } != reading.length) return phrases
        var pos = 0
        return phrases.map { p ->
            val r = reading.substring(pos, pos + p.reading.length)
            pos += p.reading.length
            Phrase(r, if (NumberForms.hasFullDigits(r)) NumberForms.toFull(p.surface) else p.surface).withHead(p.headReading, p.headSurface)
        }
    }

    override fun convertSegment(left: String, reading: String, right: String): List<String> {
        if (!NumberForms.hasFullDigits(reading)) return inner.convertSegment(left, reading, right)
        val c = inner.convertSegment(left, NumberForms.toHalf(reading), right)
        return (c.map { NumberForms.toFull(it) } + c).distinct()
    }
}
