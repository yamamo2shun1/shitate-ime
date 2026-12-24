package app.shitate.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyIconTest {
    @Test fun onlySymbolsBecomeIcons() {
        assertEquals(KeyIcon.ENTER, KeyIcon.of("↵"))
        assertEquals(KeyIcon.UNDO, KeyIcon.of("↶"))
        assertEquals(KeyIcon.BACKSPACE, KeyIcon.of("⌫"))
        for (text in listOf("確定", "検索", "空白", "あa1", "◀", "")) assertNull(text, KeyIcon.of(text))
    }

    @Test fun iconsAreAboutTheSameSizeAndCentered() {
        for (icon in KeyIcon.entries) {
            val ink = icon.ink(1f)
            assertTrue("$icon の幅", ink.left + ink.right in 19f..24f)
            assertTrue("$icon の高さ", ink.top + ink.bottom in 16f..19f)
            assertEquals("$icon の左右のずれ", 0f, (ink.right - ink.left) / 2, 0.6f)
            assertEquals("$icon の上下のずれ", 0f, (ink.bottom - ink.top) / 2, 0.6f)
        }
    }

    @Test fun inkIncludesTheStrokeAndScales() {
        val ink = KeyIcon.ENTER.ink(2f)
        assertEquals((10f + 1.1f) * 2, ink.left, 1e-4f)
        assertEquals((7.5f + 1.1f) * 2, ink.top, 1e-4f)
        assertEquals((10f + 1.1f) * 2, ink.right, 1e-4f)
        assertEquals((7.5f + 1.1f) * 2, ink.bottom, 1e-4f)
    }

    @Test fun iconsFitTheKeyWithoutShrinkingUnlessItIsTiny() {
        val inks = KeyIcon.entries.map { it.ink(1f) }
        assertEquals("標準の高さ", 1f, KeyboardFit.centerScale(63f, 60f, inks, 1f), 0f)
        assertEquals("横画面で高さ 80%", 1f, KeyboardFit.centerScale(63f, 25.7f, inks, 1f), 0f)
        // 端末の字が 2 倍で、キーが低い: キーに収まるまで縮める
        val large = KeyIcon.entries.map { it.ink(2f) }
        val scale = KeyboardFit.centerScale(63f, 25.7f, large, 1f)
        assertTrue("$scale", scale < 1f)
        for (ink in large) assertTrue(maxOf(ink.top, ink.bottom) * scale <= 25.7f / 2 - 1 + 1e-3f)
    }
}
