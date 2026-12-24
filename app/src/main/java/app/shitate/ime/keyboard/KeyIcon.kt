package app.shitate.ime.keyboard

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 12 キーの画面の動作のキーに、[label] の字のかわりに線で描く図 (Android に依存しない。単体テストで確かめる)。
 * 字のままだと、端末のフォントによって大きさ・太さ・位置がばらばらになる (↵ が特に小さく、下に寄る)。
 *
 * [lines] は折れ線の点 (x, y の順。キーの真ん中が 0)。長さの単位は、標準の字の大きさで 1dp になるもの
 */
enum class KeyIcon(val label: String, val stroke: Float, val lines: List<FloatArray>) {
    /** 右上から下りて左へ向かう矢印 */
    ENTER(
        "↵", 2.2f,
        listOf(floatArrayOf(10f, -7.5f, 10f, 1.5f, -10f, 1.5f), floatArrayOf(-4f, -4.5f, -10f, 1.5f, -4f, 7.5f)),
    ),

    /** 下から右を回って左へ戻る矢印 */
    UNDO(
        "↶", 2f,
        listOf(
            floatArrayOf(-9f, -3f) + rightHalfCircle(3f, 2.5f, 5.5f) + floatArrayOf(-4f, 8f),
            floatArrayOf(-3.5f, -8.5f, -9f, -3f, -3.5f, 2.5f),
        ),
    ),

    /** 左がとがった札と、中の × */
    BACKSPACE(
        "⌫", 2f,
        listOf(
            floatArrayOf(-11f, 0f, -5f, -7.5f, 10f, -7.5f, 10f, 7.5f, -5f, 7.5f, -11f, 0f),
            floatArrayOf(-0.5f, -3f, 5.5f, 3f), floatArrayOf(5.5f, -3f, -0.5f, 3f),
        ),
    );

    /** 1 単位を [unit] px で描いたときの外形 (線の太さを含む) */
    fun ink(unit: Float): KeyboardFit.Ink {
        val xs = lines.flatMap { line -> line.filterIndexed { i, _ -> i % 2 == 0 } }
        val ys = lines.flatMap { line -> line.filterIndexed { i, _ -> i % 2 == 1 } }
        val half = stroke / 2
        return KeyboardFit.Ink((half - xs.min()) * unit, (half - ys.min()) * unit, (xs.max() + half) * unit, (ys.max() + half) * unit)
    }

    companion object {
        /** [label] の字のかわりに描く図 (「確定」「検索」など、字のまま出すものは null) */
        fun of(label: String): KeyIcon? = entries.firstOrNull { it.label == label }
    }
}

/** ([cx], [cy]) を中心に、真上から右を回って真下までの半円の点 */
private fun rightHalfCircle(cx: Float, cy: Float, r: Float): FloatArray {
    val steps = 24
    return FloatArray((steps + 1) * 2) { i ->
        val a = PI * (i / 2) / steps
        if (i % 2 == 0) cx + r * sin(a).toFloat() else cy - r * cos(a).toFloat()
    }
}
