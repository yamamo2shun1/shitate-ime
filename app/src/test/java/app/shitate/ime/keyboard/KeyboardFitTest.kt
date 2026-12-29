package app.shitate.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardFitTest {
    private val d = 2.5f   // 1dp = 2.5px

    @Test fun narrowScreensUseTheFullWidth() {
        assertEquals(1000, KeyboardFit.contentWidth(1000, d))   // 400dp (縦持ちのスマートフォン)
        assertEquals(1075, KeyboardFit.contentWidth(1075, d))   // 430dp (大きいスマートフォン): 削らない
        assertEquals(1497, KeyboardFit.contentWidth(1497, d))   // 599dp
    }

    @Test fun wideScreensAreCapped() {
        assertEquals(1050, KeyboardFit.contentWidth(1500, d))   // 600dp → 420dp
        assertEquals(1050, KeyboardFit.contentWidth(2200, d))   // 横画面 880dp → 420dp
    }

    @Test fun heightFitsShortScreens() {
        val rows = 264f
        assertEquals(1f, KeyboardFit.heightFit(800, rows), 0f)            // 縦画面: そのまま
        assertEquals(1f, KeyboardFit.heightFit(600, rows), 0f)            // 600 × 0.45 = 270 ≥ 264
        assertEquals(400 * 0.45f / rows, KeyboardFit.heightFit(400, rows), 1e-6f)   // 横画面: 低くする
        assertEquals(KeyboardFit.MIN_HEIGHT_FIT, KeyboardFit.heightFit(250, rows), 0f)   // 下限より低くしない
        assertEquals(1f, KeyboardFit.heightFit(0, rows), 0f)              // 分からなければそのまま
    }

    @Test fun sideFromKey() {
        assertEquals(KeyboardSide.LEFT, KeyboardSide.fromKey("left"))
        assertEquals(KeyboardSide.RIGHT, KeyboardSide.fromKey(null))
        assertEquals(KeyboardSide.RIGHT, KeyboardSide.fromKey("unknown"))
        assertEquals(KeyboardSide.RIGHT, KeyboardSide.fromKey("center"))   // 中央は無くした
    }

    // 字の外形のおよその値 (22sp の g と b、10sp の数字と小文字。1px = 1dp)
    private val g = KeyboardFit.Ink(6f, 4f, 6f, 12f)
    private val b = KeyboardFit.Ink(6f, 8.8f, 6f, 7.7f)
    private val small = KeyboardFit.Ink(3f, 4f, 3f, 3.4f)
    private val alpha = listOf(KeyboardFit.KeyInk(g, small, small, null, small), KeyboardFit.KeyInk(b, small, small, small, small))

    private fun place(height: Float, width: Float = 84f) = KeyboardFit.placeLabels(width, height, alpha, 0.7f, 1f)

    @Test fun labelsStayWhereTheyFit() {
        val p = place(60f)!!   // 高さ 100%
        assertEquals(1f, p.scale, 0f)
        assertEquals(84 * 0.34f, p.dx, 1e-4f)
        assertEquals(60 * 0.32f, p.up, 1e-4f)
        assertEquals(60 * 0.32f, p.down, 1e-4f)
    }

    @Test fun labelsMoveToTheEdgeFirst() {
        val p = place(46.8f)!!   // 高さ 80%
        assertEquals("まだ縮めない", 1f, p.scale, 0f)
        assertEquals("上の字の上の端が、キーの端の 1 内側", 46.8f / 2 - 1, p.up + small.top, 1e-3f)
        assertEquals("下の字の下の端が、キーの端の 1 内側", 46.8f / 2 - 1, p.down + small.bottom, 1e-3f)
    }

    @Test fun labelsShrinkOnlyAsMuchAsNeeded() {
        val p = place(34.5f)!!   // 横画面
        assertTrue("${p.scale}", p.scale in 0.7f..0.99f)
        val space = (p.down - p.scale * small.top) - p.scale * g.bottom
        assertEquals("g と下の字の間が、ちょうど 1 空く", 1f, space, 0.05f)
    }

    @Test fun labelsAreLeftOutWhenTheyCannotFit() {
        assertNull(place(26.4f))              // 横画面で高さ 80%
        assertNull("幅が足りない", place(60f, width = 20f))
        assertNotNull("高さが戻れば、また出す", place(60f))
        // 端末の字が大きくて元の字が大きいときは、もっと縮められる
        assertNotNull(KeyboardFit.placeLabels(84f, 34.5f, alpha, 0.5f, 1f))
        assertNull("元から下限より小さい字は縮めない", KeyboardFit.placeLabels(84f, 34.5f, alpha, 1.2f, 1f))
    }

    @Test fun narrowKeyFollowsTheOtherKeys() {
        val key = KeyboardFit.KeyInk(small, small, small, small, small)
        val base = place(34.5f)!!   // ほかのキーは縮めて端に寄せている
        val p = KeyboardFit.placeNarrow(50f, 34.5f, key, base, 0.7f, 1f)!!
        assertEquals("字の大きさをそろえる", base.scale, p.scale, 0f)
        assertEquals(base.up, p.up, 0f)
        assertEquals(base.down, p.down, 0f)
        assertEquals("左右の字は狭い幅に合わせる", 50 * 0.34f, p.dx, 1e-4f)
    }

    @Test fun narrowKeyShrinksOnItsOwn() {
        val key = KeyboardFit.KeyInk(g, small, small, small, small)
        val base = place(60f)!!
        val p = KeyboardFit.placeNarrow(26f, 60f, key, base, 0.7f, 1f)!!
        assertTrue("${p.scale}", p.scale in 0.7f..0.99f)
        assertNull("下限でも収まらなければ出さない", KeyboardFit.placeNarrow(20f, 60f, key, base, 0.7f, 1f))
    }

    @Test fun widerEnterTakesOnlyFromTheKeyOnItsLeft() {
        val width = 590   // 左右の列は 100、真ん中の列は 130
        fun edges(scale: Float) = (0..4).map { FlickKeyboardView.colBounds(width, it, scale) }
        fun check(expected: List<Pair<Float, Float>>, actual: List<Pair<Float, Float>>) = expected.zip(actual).forEach { (e, a) ->
            assertEquals(e.first, a.first, 1e-2f)
            assertEquals(e.second, a.second, 1e-2f)
        }
        check(listOf(0f to 100f, 100f to 230f, 230f to 360f, 360f to 490f, 490f to 590f), edges(1f))
        check(listOf(0f to 100f, 100f to 230f, 230f to 360f, 360f to 440f, 440f to 590f), edges(1.5f))
    }

    @Test fun centerShrinksToTheKey() {
        assertEquals(1f, KeyboardFit.centerScale(84f, 60f, listOf(g, b), 1f), 0f)
        val wide = KeyboardFit.Ink(50f, 10f, 50f, 8f)   // 大きい字の「WXYZ」
        assertEquals(41 / 50f, KeyboardFit.centerScale(84f, 60f, listOf(g, wide), 1f), 1e-4f)
        assertEquals(9 / 12f, KeyboardFit.centerScale(84f, 20f, listOf(g), 1f), 1e-4f)
    }
}
