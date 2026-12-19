package app.shitate.ime.keyboard

import org.junit.Assert.assertEquals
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
}
