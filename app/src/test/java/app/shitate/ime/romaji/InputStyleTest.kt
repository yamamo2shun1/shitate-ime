package app.shitate.ime.romaji

import app.shitate.ime.romaji.InputStyle.Punctuation
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class InputStyleTest {
    private val table = RomajiTable.parse(File("src/main/assets/romaji_default.tsv").readText())

    private fun type(keys: String, style: InputStyle): String =
        RomajiComposer(table, style).also { c -> keys.forEach { c.input(it) } }.commit()

    @Test fun defaultKeepsTable() {
        val s = InputStyle()
        assertEquals("か、き。1(@)！", type("ka,ki.1(@)!", s))
        assertEquals(" ", s.space(shift = false))
        assertEquals(InputStyle.FULL_SPACE, s.space(shift = true))
    }

    @Test fun punctuationPairs() {
        assertEquals("か，き．", type("ka,ki.", InputStyle(punctuation = Punctuation.COMMA_PERIOD)))
        assertEquals("か、き．", type("ka,ki.", InputStyle(punctuation = Punctuation.TOUTEN_PERIOD)))
        assertEquals("か，き。", type("ka,ki.", InputStyle(punctuation = Punctuation.COMMA_KUTEN)))
        assertEquals("，．", Punctuation.COMMA_PERIOD.label)
        assertEquals(Punctuation.COMMA_KUTEN, Punctuation.fromKey("comma_kuten"))
        assertEquals(Punctuation.TOUTEN_KUTEN, Punctuation.fromKey("unknown"))
    }

    @Test fun fullWidthDigitsAndSymbols() {
        // 表にある ! ~ は表のとおり (！ 〜)、表に無い ( @ ) と数字を設定に従って変える
        assertEquals("１２(@)！", type("12(@)!", InputStyle(fullWidthDigits = true)))
        assertEquals("12（＠）！", type("12(@)!", InputStyle(fullWidthSymbols = true)))
        assertEquals("１２（＠）〜", type("12(@)~", InputStyle(fullWidthDigits = true, fullWidthSymbols = true)))
        // 英字はそのまま
        assertEquals('q', InputStyle(fullWidthSymbols = true).literal('q'))
    }

    @Test fun separatorAfterDigits() {
        // 数字の直後の , . は数字と同じ幅。かなの後は句読点
        assertEquals("3.14,1,000えん。", type("3.14,1,000enn.", InputStyle()))
        assertEquals("３．１４，１，０００えん、", type("3.14,1,000enn,", InputStyle(fullWidthDigits = true)))
        assertEquals("1.5か，", type("1.5ka,", InputStyle(punctuation = Punctuation.COMMA_PERIOD)))
    }

    @Test fun fullWidthSpace() {
        val s = InputStyle(fullWidthSpace = true)
        assertEquals(InputStyle.FULL_SPACE, s.space(shift = false))
        assertEquals(" ", s.space(shift = true))
    }
}
