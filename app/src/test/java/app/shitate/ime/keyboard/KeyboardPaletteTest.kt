package app.shitate.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardPaletteTest {
    @Test fun blendsColors() {
        assertEquals(0xFF000000.toInt(), KeyboardPalette.blend(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), KeyboardPalette.blend(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f))
        assertEquals(0xFF808080.toInt(), KeyboardPalette.blend(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
        assertEquals(0xFF402000.toInt(), KeyboardPalette.blend(0xFF804000.toInt(), 0xFF000000.toInt(), 0.5f))
    }

    @Test fun picksReadableText() {
        assertEquals(0xFFFFFFFF.toInt(), KeyboardPalette.contrastText(0xFF1A73E8.toInt()))
        assertEquals(0xFF202124.toInt(), KeyboardPalette.contrastText(0xFFF8B62D.toInt()))
        assertEquals(0xFF202124.toInt(), KeyboardPalette.contrastText(0xFFFFFFFF.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), KeyboardPalette.contrastText(0xFF000000.toInt()))
    }

    @Test fun readsAndWritesHex() {
        assertEquals("#F8B62D", KeyboardPalette.toHex(0xFFF8B62D.toInt()))
        assertEquals(0xFFF8B62D.toInt(), KeyboardPalette.parseHex("#f8b62d"))
        assertEquals(0xFFF8B62D.toInt(), KeyboardPalette.parseHex(" F8B62D "))
        assertEquals(0xFFFFAA00.toInt(), KeyboardPalette.parseHex("#FA0"))
        assertNull(KeyboardPalette.parseHex("#12345"))
        assertNull(KeyboardPalette.parseHex("#GGGGGG"))
        assertNull(KeyboardPalette.parseHex(""))
    }

    @Test fun buildsColorsFromCustom() {
        val c = CustomColors(0xFF000000.toInt(), 0xFF404040.toInt(), 0xFF202020.toInt(), 0xFFFFFFFF.toInt(), 0xFFF8B62D.toInt())
        val k = KeyboardPalette.fromCustom(c)
        assertEquals(0xFF707070.toInt(), k.pressed)
        assertEquals(0xFF999999.toInt(), k.hint)
        assertEquals(0xFF202124.toInt(), k.accentText)
        assertEquals(c, KeyboardPalette.toCustom(k))
        assertEquals(KeyboardTheme.CUSTOM, KeyboardTheme.fromKey("custom"))
        assertEquals(KeyboardTheme.STANDARD, KeyboardTheme.fromKey("unknown"))
    }
}
