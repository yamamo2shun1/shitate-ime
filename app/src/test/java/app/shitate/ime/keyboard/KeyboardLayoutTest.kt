package app.shitate.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KeyboardLayoutTest {
    private val layout = KeyboardLayout.parse(File("src/main/assets/keyboard_layout.tsv").readText())

    @Test fun bundledFlickFaces() {
        for (name in listOf(KeyboardLayout.KANA, KeyboardLayout.ALPHA, KeyboardLayout.NUMBER)) {
            assertEquals(name, KeyboardLayout.KEYS, layout.flick[name]?.size)
        }
        val a = layout.flick.getValue(KeyboardLayout.KANA)[0]
        assertEquals("あ", a.center)
        assertEquals("い", a.at(FlickDirection.LEFT))
        assertEquals("う", a.at(FlickDirection.UP))
        assertEquals("え", a.at(FlickDirection.RIGHT))
        assertEquals("お", a.at(FlickDirection.DOWN))
        assertEquals("dakuten", layout.flick.getValue(KeyboardLayout.KANA)[9].special)
        assertEquals("case", layout.flick.getValue(KeyboardLayout.ALPHA)[9].special)
    }

    @Test fun bundledPages() {
        assertTrue(layout.symbols.size >= 2)
        assertTrue(layout.emoji.size >= 2)
        assertTrue(layout.emoji.all { it.items.isNotEmpty() })
        assertTrue("、" in layout.recentSymbols)
    }

    @Test fun parseKeepsSymbolRowsStartingWithHashOrAt() {
        val l = KeyboardLayout.parse("# c\nsymbols\tA\nrow\t#\t@\t\nrow\tx\nemoji\tB\nrow\t😀\nrecent\t、\n")
        assertEquals(listOf("#", "@", "x"), l.symbols[0].items)
        assertEquals("A", l.symbols[0].title)
        assertEquals(listOf("😀"), l.emoji[0].items)
        // 12 キーそろわない面は捨てる
        assertNull(KeyboardLayout.parse("flick\tkana\nkey\tあ\n").flick[KeyboardLayout.KANA])
    }

    @Test fun flickDirection() {
        assertEquals(FlickDirection.CENTER, FlickDirection.of(3f, -4f, 10f))
        assertEquals(FlickDirection.LEFT, FlickDirection.of(-30f, 5f, 10f))
        assertEquals(FlickDirection.UP, FlickDirection.of(5f, -30f, 10f))
        assertEquals(FlickDirection.RIGHT, FlickDirection.of(30f, 20f, 10f))
        assertEquals(FlickDirection.DOWN, FlickDirection.of(-5f, 30f, 10f))
    }
}

class KeyboardPrefsTest {
    @Test fun pushRecentMovesToFrontAndCaps() {
        assertEquals(listOf("★", "、", "。"), KeyboardPrefs.pushRecent(listOf("、", "★", "。"), "★"))
        val many = (1..40).map { it.toString() }
        val pushed = KeyboardPrefs.pushRecent(many, "x")
        assertEquals(KeyboardPrefs.MAX_RECENT, pushed.size)
        assertEquals("x", pushed[0])
    }
}
