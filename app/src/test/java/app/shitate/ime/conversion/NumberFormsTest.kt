package app.shitate.ime.conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberFormsTest {
    @Test fun kanjiNumbers() {
        assertEquals("〇", NumberForms.kanji(0))
        assertEquals("十", NumberForms.kanji(10))
        assertEquals("百二十三", NumberForms.kanji(123))
        assertEquals("千", NumberForms.kanji(1000))
        assertEquals("二千二十六", NumberForms.kanji(2026))
        assertEquals("一万", NumberForms.kanji(10000))
        assertEquals("千二百三十四万五千六百七十八", NumberForms.kanji(12345678))
        assertEquals("一億一", NumberForms.kanji(100000001))
    }

    @Test fun daijiNumbers() {
        assertEquals("壱萬弐阡", NumberForms.daiji(12000))
        assertEquals("壱拾", NumberForms.daiji(10))
        assertEquals("参阡伍佰", NumberForms.daiji(3500))
    }

    @Test fun circledAndRoman() {
        assertEquals("①", NumberForms.circled(1))
        assertEquals("⑳", NumberForms.circled(20))
        assertEquals("㉑", NumberForms.circled(21))
        assertEquals("㉟", NumberForms.circled(35))
        assertEquals("㊱", NumberForms.circled(36))
        assertEquals("㊿", NumberForms.circled(50))
        assertEquals(null, NumberForms.circled(51))
        assertEquals("Ⅻ" to "ⅻ", NumberForms.roman(12))
        assertEquals("Ⅰ" to "ⅰ", NumberForms.roman(1))
        assertEquals(null, NumberForms.roman(13))
    }

    @Test fun extrasForNumbers() {
        assertEquals(listOf("⑫", "Ⅻ", "ⅻ", "壱拾弐"), NumberForms.extras("12"))
        assertEquals(listOf("壱萬弐阡"), NumberForms.extras("12000"))
        assertEquals(listOf("⑫", "Ⅻ", "ⅻ", "壱拾弐"), NumberForms.extras("１２"))
        assertEquals(emptyList<String>(), NumberForms.extras("0120"))
        assertEquals(emptyList<String>(), NumberForms.extras("0"))
        assertEquals(emptyList<String>(), NumberForms.extras("12えん"))
        assertEquals(listOf("３．１４", "三・一四"), NumberForms.extras("3.14"))
        assertEquals(listOf("１，０００", "千"), NumberForms.extras("1,000"))
        assertEquals(listOf("１，０００", "千", "1,000"), NumberForms.extras("１，０００"))
    }

    @Test fun trailingDigitsMoveToSixth() {
        assertEquals(
            listOf("一", "位置", "市", "イチ", "いち", "1", "１", "壱", "位地"),
            NumberForms.liftTrailingDigits(listOf("一", "位置", "市", "イチ", "いち", "壱", "位地", "1", "１")),
        )
        // 数字どうしの順 (全角が先のとき) は変えない
        assertEquals(
            listOf("六", "録", "ロク", "ろく", "禄", "６", "6", "陸"),
            NumberForms.liftTrailingDigits(listOf("六", "録", "ロク", "ろく", "禄", "陸", "６", "6")),
        )
        // 2 桁
        assertEquals(
            listOf("十", "重", "銃", "中", "獣", "10", "１０", "住"),
            NumberForms.liftTrailingDigits(listOf("十", "重", "銃", "中", "獣", "住", "10", "１０")),
        )
    }

    @Test fun digitsStayWhenNotPushedBack() {
        for (c in listOf(
            listOf("12", "１２", "十二", "重に", "銃に", "十に", "住に"),            // 数字が前にある
            listOf("5", "五", "後", "語", "御", "誤", "５"),                        // 前にも後ろにもある
            listOf("一", "位置", "市", "イチ", "いち", "壱", "1", "1️⃣"),              // 後ろが数字だけの表記で終わらない
            listOf("一", "位置", "市", "イチ", "いち", "壱", "1月"),
            listOf("零", "〇", "ゼロ", "ぜろ", "0", "０"),                          // ほかの候補が 5 個より少ない
            listOf("零", "〇", "ゼロ", "ぜろ", "絶狼", "0", "０"),                  // ちょうど 5 個 (もう 6 番目にある)
            listOf("1", "１"),                                                    // 全部が数字
            emptyList(),
        )) assertEquals(c, NumberForms.liftTrailingDigits(c))
    }

    @Test fun widths() {
        assertTrue(NumberForms.hasFullDigits("２０００えん"))
        assertFalse(NumberForms.hasFullDigits("2000えん"))
        assertEquals("2,000.5えん", NumberForms.toHalf("２，０００．５えん"))
        assertEquals("あ，い．", NumberForms.toHalf("あ，い．"))
        assertEquals("２，０００円", NumberForms.toFull("2,000円"))
        assertEquals("２０００円, です.", NumberForms.toFull("2000円, です."))
    }

    @Test fun fullWidthConverterUsesHalfDigitsForEngine() {
        val fake = object : Conversion.Converter {
            var lastReading = ""
            override fun convertPhrases(left: String, reading: String, right: String, keys: String, spanEnd: IntArray): List<Phrase> {
                lastReading = reading
                return listOf(Phrase("2000", "2000"), Phrase("えん", "円"))
            }
            override fun convertSegment(left: String, reading: String, right: String): List<String> {
                lastReading = reading
                return listOf("2000円", "2,000円", "二千円")
            }
        }
        val c = FullWidthNumberConverter(fake)
        assertEquals(listOf(Phrase("２０００", "２０００"), Phrase("えん", "円")), c.convertPhrases("", "２０００えん", ""))
        assertEquals("2000えん", fake.lastReading)
        assertEquals(listOf("２０００円", "２，０００円", "二千円", "2000円", "2,000円"), c.convertSegment("", "２０００えん", ""))
        // 全角の数字が無ければそのまま
        assertEquals(listOf("2000円", "2,000円", "二千円"), c.convertSegment("", "2000えん", ""))
    }
}
