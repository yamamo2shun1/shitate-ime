package app.shitate.ime.keyboard

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** 物理キーボードの配列 (res/raw の .kcm と res/xml/keyboard_layouts.xml)。書き間違いはビルドで分からないので、ここで確かめる */
class KeyboardLayoutsTest {

    /** [codes] はキーの番号 -> キーコード、[keys] はキーコード -> (そのまま, Shift) の文字 */
    private class Kcm(val codes: Map<Int, String>, val keys: Map<String, Pair<Char, Char>>)

    /** Android の読み方 (KeyCharacterMap.cpp) のうち、この配列で使う書き方だけを読む。ほかの書き方や重なりは失敗にする */
    private fun read(name: String): Kcm {
        val codes = LinkedHashMap<Int, String>()
        val keys = LinkedHashMap<String, Pair<Char, Char>>()
        var type: String? = null
        var key: String? = null
        val chars = HashMap<String, Char>()
        File("src/main/res/raw/$name.kcm").readLines().forEachIndexed { i, raw ->
            val line = raw.trim()
            val at = "$name.kcm:${i + 1}: $line"
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val words = line.split(Regex("\\s+"))
            val open = key
            when {
                open != null && line == "}" -> {
                    assertEquals(at, chars["base"], chars["label"])
                    val base = chars.getValue("base")
                    assertTrue("重なり $at", keys.put(open, base to (chars["shift"] ?: base)) == null)
                    key = null
                }
                open != null -> {
                    val m = Regex("(label|base|shift):\\s+'(\\\\[\\\\'\"]|[^\\\\'])'").matchEntire(line)
                    assertTrue(at, m != null)
                    val (property, char) = m!!.destructured
                    assertTrue("重なり $at", chars.put(property, char.last()) == null)
                }
                words[0] == "type" && words.size == 2 && type == null -> type = words[1]
                words[0] == "map" && words[1] == "key" && words.size == 4 ->
                    assertTrue("重なり $at", codes.put(words[2].toInt(), words[3]) == null)
                words[0] == "key" && words.size == 3 && words[2] == "{" -> {
                    key = words[1]
                    chars.clear()
                }
                else -> throw AssertionError("読めない $at")
            }
        }
        assertEquals("OVERLAY", type)
        assertEquals("閉じていないキー", null, key)
        return Kcm(codes, keys)
    }

    @Test
    fun jisLayoutTypesWhatIsPrintedOnTheKeys() {
        val jis = read("keyboard_layout_jis")
        assertEquals(
            mapOf(41 to "ZENKAKU_HANKAKU", 26 to "AT", 27 to "LEFT_BRACKET", 43 to "RIGHT_BRACKET"),
            jis.codes,
        )
        assertEquals(
            mapOf(
                "2" to ('2' to '"'),
                "6" to ('6' to '&'),
                "7" to ('7' to '\''),
                "8" to ('8' to '('),
                "9" to ('9' to ')'),
                "0" to ('0' to '0'),
                "MINUS" to ('-' to '='),
                "EQUALS" to ('^' to '~'),
                "YEN" to ('\\' to '|'),
                "AT" to ('@' to '`'),
                "LEFT_BRACKET" to ('[' to '{'),
                "SEMICOLON" to (';' to '+'),
                "APOSTROPHE" to (':' to '*'),
                "RIGHT_BRACKET" to (']' to '}'),
                "RO" to ('\\' to '_'),
            ),
            jis.keys,
        )
    }

    @Test
    fun usLayoutChangesNothing() {
        val us = read("keyboard_layout_us")
        assertTrue(us.codes.isEmpty())
        assertTrue(us.keys.isEmpty())
    }

    /** 言語を書くと自動で選ばれ、US 配列のキーボードを使っている人の配列が変わってしまう。名前を変えると、選んだ配列が外れる */
    @Test
    fun layoutsAreListedWithoutLocale() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/keyboard_layouts.xml"))
        val nodes = doc.getElementsByTagName("keyboard-layout")
        val layouts = (0 until nodes.length).map { nodes.item(it) as Element }
        assertEquals(
            listOf("jis" to "@raw/keyboard_layout_jis", "us" to "@raw/keyboard_layout_us"),
            layouts.map { it.getAttribute("android:name") to it.getAttribute("android:keyboardLayout") },
        )
        for (layout in layouts) assertTrue(!layout.hasAttribute("android:keyboardLocale"))
    }
}
