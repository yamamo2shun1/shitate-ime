package app.shitate.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KeyLabelsTest {
    private val layout = KeyboardLayout.parse(File("src/main/assets/keyboard_layout.tsv").readText())
    private val sides = FlickDirection.entries - FlickDirection.CENTER

    /** [face] の面で添える字を、「真ん中の字:左上右下」の形で (添える字の無いキーは入れない) */
    private fun shown(face: String, labels: KeyLabels): List<String> = layout.flick.getValue(face).mapNotNull { k ->
        val s = sides.joinToString("") { labels.side(k, it).orEmpty() }
        if (s.isEmpty()) null else "${k.center}:$s"
    }

    @Test fun kanaKeepsOnlyTheEightSymbols() {
        // 「゛゜小」の上の「゜」は入らない
        assertEquals(listOf("や:（）", "わ:ー～", "、:。？！…"), shown(KeyboardLayout.KANA, KeyLabels.SYMBOLS))
    }

    @Test fun alphaKeepsDigitsAndSymbols() {
        assertEquals(
            listOf("@:-_/1", "a:2", "d:3", "g:4", "j:5", "m:6", "p:7", "t:8", "w:9", "':\":;0", ".:,?!"),
            shown(KeyboardLayout.ALPHA, KeyLabels.SYMBOLS),
        )
        // 英字を隠すキーだけ、真ん中に「abc」とまとめる
        val grouped = layout.flick.getValue(KeyboardLayout.ALPHA).filter { it.special != "case" && KeyLabels.SYMBOLS.hidesAny(it) }
        assertEquals(listOf("a", "d", "g", "j", "m", "p", "t", "w"), grouped.map { it.center })
    }

    @Test fun numberHasNoSymbolsOnly() {
        assertEquals(listOf(KeyLabels.NONE, KeyLabels.ALL), KeyLabels.options(KeyboardLayout.NUMBER))
        for (face in listOf(KeyboardLayout.KANA, KeyboardLayout.ALPHA)) assertEquals(listOf(KeyLabels.NONE, KeyLabels.SYMBOLS, KeyLabels.ALL), KeyLabels.options(face))
        assertTrue("8:〒々〆" in shown(KeyboardLayout.NUMBER, KeyLabels.ALL))
    }

    @Test fun allAndNone() {
        for ((face, keys) in layout.flick) for (k in keys) {
            if (k.special == "dakuten" || k.special == "case") {
                for (l in KeyLabels.entries) for (dir in sides) assertEquals("$face ${k.center}", null, l.side(k, dir))
                continue
            }
            for (dir in sides) {
                assertEquals(k.at(dir), KeyLabels.ALL.side(k, dir))
                assertEquals(null, KeyLabels.NONE.side(k, dir))
            }
            assertFalse(KeyLabels.ALL.hidesAny(k))
        }
    }

    @Test fun lettersAndSymbols() {
        for (s in listOf("ー", "～", "…", "。", "（", "1", "１", "→", "¥", "゛")) assertTrue(s, KeyLabels.isSymbol(s))
        for (s in listOf("あ", "ア", "a", "Ａ", "々", "〆", "小", "é")) assertFalse(s, KeyLabels.isSymbol(s))
    }
}
