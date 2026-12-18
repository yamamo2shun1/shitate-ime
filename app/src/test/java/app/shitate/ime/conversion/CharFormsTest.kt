package app.shitate.ime.conversion

import org.junit.Assert.assertEquals
import org.junit.Test

class CharFormsTest {
    @Test fun hiraganaAndKatakana() {
        assertEquals("きゃっしゅ", CharForms.apply(CharForm.HIRAGANA, "キャッシュ", null, ""))
        assertEquals("キャッシュー", CharForms.apply(CharForm.KATAKANA, "きゃっしゅー", null, ""))
    }

    @Test fun halfKatakanaSplitsVoicedMarks() {
        assertEquals("ｶﾞｯｺｳ", CharForms.apply(CharForm.HALF_KATAKANA, "がっこう", null, ""))
        assertEquals("ﾊﾟｰﾃｨｰ", CharForms.apply(CharForm.HALF_KATAKANA, "ぱーてぃー", null, ""))
        assertEquals("ｳﾞｧｲｵﾘﾝ｡", CharForms.apply(CharForm.HALF_KATAKANA, "ゔぁいおりん。", null, ""))
        assertEquals("ｱ1A", CharForms.apply(CharForm.HALF_KATAKANA, "あ１Ａ", null, ""))
    }

    @Test fun alnumUsesTypedKeys() {
        assertEquals("tokyo", CharForms.apply(CharForm.HALF_ALNUM, "ときょ", "tokyo", "東京"))
        assertEquals("ｔｏｋｙｏ", CharForms.apply(CharForm.FULL_ALNUM, "ときょ", "tokyo", "東京"))
    }

    @Test fun alnumCyclesCaseOnRepeat() {
        var s = CharForms.apply(CharForm.HALF_ALNUM, "あ", "abc", "あ")
        assertEquals("abc", s)
        s = CharForms.apply(CharForm.HALF_ALNUM, "あ", "abc", s); assertEquals("ABC", s)
        s = CharForms.apply(CharForm.HALF_ALNUM, "あ", "abc", s); assertEquals("Abc", s)
        s = CharForms.apply(CharForm.HALF_ALNUM, "あ", "abc", s); assertEquals("abc", s)
        // 全角も同じ
        s = CharForms.apply(CharForm.FULL_ALNUM, "あ", "abc", "ａｂｃ"); assertEquals("ＡＢＣ", s)
        // 半角から全角へ移ると小文字から
        assertEquals("ａｂｃ", CharForms.apply(CharForm.FULL_ALNUM, "あ", "abc", "ABC"))
    }

    @Test fun alnumWithoutLettersDoesNotCycle() {
        assertEquals("123", CharForms.apply(CharForm.HALF_ALNUM, "123", "123", "123"))
    }

    @Test fun alnumFallsBackToReading() {
        assertEquals("あいう", CharForms.apply(CharForm.HALF_ALNUM, "あいう", null, ""))
    }

    @Test fun halfFollowsCurrentForm() {
        // カタカナ・ひらがな・漢字のときは半角カタカナ
        assertEquals("ﾄｳｷｮｳ", CharForms.apply(CharForm.HALF, "とうきょう", "toukyou", "トウキョウ"))
        assertEquals("ﾄｳｷｮｳ", CharForms.apply(CharForm.HALF, "とうきょう", "toukyou", "とうきょう"))
        assertEquals("ﾄｳｷｮｳ", CharForms.apply(CharForm.HALF, "とうきょう", "toukyou", "東京"))
        // 全角英数のときは半角英数 (大文字はそのまま)
        assertEquals("toukyou", CharForms.apply(CharForm.HALF, "とうきょう", "toukyou", "ｔｏｕｋｙｏｕ"))
        assertEquals("TOUKYOU", CharForms.apply(CharForm.HALF, "とうきょう", "toukyou", "ＴＯＵＫＹＯＵ"))
        // もう半角英数なら大文字・頭だけ大文字へ
        assertEquals("TOUKYOU", CharForms.apply(CharForm.HALF, "とうきょう", "toukyou", "toukyou"))
    }

    @Test fun widths() {
        assertEquals("Ａ！　～", CharForms.toFullWidth("A! ~"))
        assertEquals("A! ~", CharForms.toHalfWidth("Ａ！　～"))
    }
}
