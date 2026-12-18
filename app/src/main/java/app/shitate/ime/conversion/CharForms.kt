package app.shitate.ime.conversion

import java.text.Normalizer

/** 読みを変える字の種類 (F6〜F10 の変換キー) */
enum class CharForm {
    /** ひらがな */
    HIRAGANA,
    /** 全角カタカナ */
    KATAKANA,
    /** 半角カタカナ */
    HALF_KATAKANA,
    /** 全角英数 (打ったキーのまま) */
    FULL_ALNUM,
    /** 半角英数 (打ったキーのまま) */
    HALF_ALNUM,
    /** いま出している字を半角にする (全角英数 → 半角英数、それ以外 → 半角カタカナ) */
    HALF,
}

/**
 * 読みをひらがな・カタカナ・半角カタカナ・全角英数・半角英数に変える。Android に依存しない (単体テストで確かめる)。
 */
object CharForms {

    /**
     * [reading] を [form] の字にする。
     * 英数は打ったキー ([keys]。分からなければ読みそのもの) から作り、いま出している [current] が同じ英数なら
     * 小文字 → 大文字 → 頭だけ大文字 → 小文字 … の順に変える (同じキーを続けて押したとき)。
     */
    fun apply(form: CharForm, reading: String, keys: String?, current: String): String = when (form) {
        CharForm.HIRAGANA -> toHiragana(reading)
        CharForm.KATAKANA -> Conversion.toKatakana(reading)
        CharForm.HALF_KATAKANA -> toHalfKatakana(reading)
        CharForm.HALF_ALNUM -> nextCase(toHalfWidth(keys ?: reading), current) { it }
        CharForm.FULL_ALNUM -> nextCase(toHalfWidth(keys ?: reading), current) { toFullWidth(it) }
        CharForm.HALF -> when {
            // 全角英数を出している: 大文字・小文字はそのままで半角に
            current.isNotEmpty() && current.all { it in '！'..'～' || it == '\u3000' } -> toHalfWidth(current)
            // もう半角英数: 半角英数のキーと同じく、大文字・頭だけ大文字に変えていく
            current.isNotEmpty() && current.all { it in '!'..'~' || it == ' ' } -> apply(CharForm.HALF_ALNUM, reading, keys, current)
            // ひらがな・カタカナ・漢字など: 読みを半角カタカナに
            else -> toHalfKatakana(reading)
        }
    }

    /** 小文字 → 大文字 → 頭だけ大文字 → 小文字 … (いま出している字が並びのどれでもなければ小文字) */
    private fun nextCase(base: String, current: String, width: (String) -> String): String {
        val lower = base.lowercase()
        val cycle = listOf(lower, lower.uppercase(), lower.replaceFirstChar { it.uppercaseChar() })
            .map(width).distinct()
        val i = cycle.indexOf(current)
        return if (i < 0) cycle[0] else cycle[(i + 1) % cycle.size]
    }

    /** カタカナをひらがなにする (ァ〜ヶ・ヽヾ。それ以外はそのまま) */
    fun toHiragana(s: String): String = buildString(s.length) {
        for (c in s) {
            append(
                when (c) {
                    in 'ァ'..'ヶ' -> c - 0x60
                    'ヽ', 'ヾ' -> c - 0x60
                    else -> c
                }
            )
        }
    }

    /** 英数・記号 (! 〜 ~) と空白を全角にする */
    fun toFullWidth(s: String): String = buildString(s.length) {
        for (c in s) {
            append(
                when (c) {
                    in '!'..'~' -> c + 0xFEE0
                    ' ' -> '　'
                    else -> c
                }
            )
        }
    }

    /** 全角の英数・記号と空白を半角にする */
    fun toHalfWidth(s: String): String = buildString(s.length) {
        for (c in s) {
            append(
                when (c) {
                    in '！'..'～' -> c - 0xFEE0
                    '　' -> ' '
                    else -> c
                }
            )
        }
    }

    private const val FULL_KANA = "アイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワヲンァィゥェォャュョッヮヰヱヵヶー。「」、・"
    private const val HALF_KANA = "ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾁﾂﾃﾄﾅﾆﾇﾈﾉﾊﾋﾌﾍﾎﾏﾐﾑﾒﾓﾔﾕﾖﾗﾘﾙﾚﾛﾜｦﾝｧｨｩｪｫｬｭｮｯﾜｲｴｶｹｰ｡｢｣､･"

    /** 半角カタカナにする (ひらがなもカタカナにしてから。濁点・半濁点は分ける。英数・記号も半角に) */
    fun toHalfKatakana(s: String): String {
        val decomposed = Normalizer.normalize(Conversion.toKatakana(toHalfWidth(s)), Normalizer.Form.NFD)
        return buildString(decomposed.length) {
            for (c in decomposed) {
                val i = FULL_KANA.indexOf(c)
                append(
                    when {
                        i >= 0 -> HALF_KANA[i]
                        c == '゙' || c == '゛' -> 'ﾞ'
                        c == '゚' || c == '゜' -> 'ﾟ'
                        else -> c
                    }
                )
            }
        }.let { Normalizer.normalize(it, Normalizer.Form.NFC) }
    }
}
