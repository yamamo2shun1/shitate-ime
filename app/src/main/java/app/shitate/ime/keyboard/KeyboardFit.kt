package app.shitate.ime.keyboard

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 画面のキーボードを画面の大きさに合わせる計算 (Android に依存しない。単体テストで確かめる)。
 *
 * - 広い画面 (横画面・折りたたみを開いたとき。幅 [WIDE_MIN_DP] 以上) では、キーボードの幅を縦持ちのスマートフォンくらい
 *   ([MAX_WIDTH_DP] まで) にする ([contentWidth])。どちらに寄せるかは [KeyboardSide]。反対の側には候補などの欄を出す
 * - 縦の空きが少ない画面 (スマートフォンの横画面) では、キーボードの段の高さが画面の高さの [MAX_HEIGHT_FRACTION] を超えないように
 *   低くする ([heightFit])。設定の「高さ」はその上に掛ける
 * - キーの真ん中の字と上下左右の字が、重ならず、キーからはみ出さないように置く ([placeLabels]・[placeNarrow]・[centerScale])
 */
object KeyboardFit {
    const val WIDE_MIN_DP = 600
    const val MAX_WIDTH_DP = 420
    const val MAX_HEIGHT_FRACTION = 0.45f

    /** 低くするときの下限 (これより低いとキーを押し間違えやすい) */
    const val MIN_HEIGHT_FIT = 0.6f

    /** 幅 [total] (px) の画面での、キーボードの幅 (px) */
    fun contentWidth(total: Int, density: Float): Int =
        if (total >= WIDE_MIN_DP * density) min(total, (MAX_WIDTH_DP * density).toInt()) else total

    /**
     * 高さ [screenHeightDp] の画面で、標準の高さ [rowsHeightDp] (段の高さの合計) のキーボードを低くする倍率 (1 以下)。
     * 画面の高さが分からなければ 1
     */
    fun heightFit(screenHeightDp: Int, rowsHeightDp: Float): Float {
        if (screenHeightDp <= 0 || rowsHeightDp <= 0f) return 1f
        return (screenHeightDp * MAX_HEIGHT_FRACTION / rowsHeightDp).coerceIn(MIN_HEIGHT_FIT, 1f)
    }

    /** 上下左右の字を置くところ (キーの幅・高さに対する割合)。収まらないときは、上下の字だけを端へ寄せる */
    private const val SIDE_X = 0.34f
    private const val SIDE_Y = 0.32f

    /** 縮める割合を二分して探す回数 */
    private const val SEARCH_STEPS = 10

    /** 端にぴったり寄せた字を、計算の丸めではみ出したことにしないための幅 (px) */
    private const val TOLERANCE = 0.01f

    /** 字の外形: 字を置く点から左・上・右・下の端までの長さ (px)。点を越えない端は負になる */
    class Ink(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        /** 両方を覆う外形 */
        fun union(o: Ink) = Ink(max(left, o.left), max(top, o.top), max(right, o.right), max(bottom, o.bottom))
    }

    /** 1 つのキーに出す字の外形 (無い向きは null) */
    class KeyInk(val center: Ink, val left: Ink? = null, val up: Ink? = null, val right: Ink? = null, val down: Ink? = null)

    /** 上下左右の字の置き方: 字を縮める倍率 (1 以下。真ん中の字も) と、キーの真ん中から字を置く点までの長さ (px) */
    class Placement(val scale: Float, val dx: Float, val up: Float, val down: Float)

    /**
     * 幅 [width]・高さ [height] (px) のキー [keys] に、同じ大きさと位置で上下左右の字を置く置き方。
     * 今の位置で収まらなければ上下の字をキーの端へ寄せ、それでも収まらなければ [minScale] まで縮める。
     * それでも収まらなければ null (上下左右の字は出さない)。字と字の間と、キーの端との間は [space] (px) 以上空ける
     */
    fun placeLabels(width: Float, height: Float, keys: List<KeyInk>, minScale: Float, space: Float): Placement? {
        fun fits(p: Placement) = keys.all { fits(width, height, it, p, space) }
        val normal = Placement(1f, width * SIDE_X, height * SIDE_Y, height * SIDE_Y)
        if (fits(normal)) return normal
        fun atEdge(scale: Float) = Placement(
            scale, normal.dx,
            up = height / 2 - space - scale * (keys.mapNotNull { it.up?.top }.maxOrNull() ?: 0f),
            down = height / 2 - space - scale * (keys.mapNotNull { it.down?.bottom }.maxOrNull() ?: 0f),
        )
        atEdge(1f).let { if (fits(it)) return it }
        val low = min(minScale, 1f)
        if (!fits(atEdge(low))) return null
        return atEdge(largest(low, 1f) { fits(atEdge(it)) })
    }

    /**
     * ほかのキーより幅の狭いキー [key] (幅 [width]・高さ [height]) に、ほかのキーの置き方 [base] とそろえて上下左右の字を置く置き方。
     * 上下の字の位置は同じで、左右の字だけを狭い幅に合わせて寄せる。収まらなければ [minScale] まで縮め、それでも収まらなければ null
     */
    fun placeNarrow(width: Float, height: Float, key: KeyInk, base: Placement, minScale: Float, space: Float): Placement? {
        fun at(scale: Float) = Placement(scale, width * SIDE_X, base.up, base.down)
        fun fits(scale: Float) = fits(width, height, key, at(scale), space)
        if (fits(base.scale)) return at(base.scale)
        val low = min(minScale, base.scale)
        return if (fits(low)) at(largest(low, base.scale, ::fits)) else null
    }

    /** 収まる倍率 [low] と収まらない倍率 [high] の間で、[fits] が収まるとする、できるだけ大きい倍率 */
    private fun largest(low: Float, high: Float, fits: (Float) -> Boolean): Float {
        var l = low
        var h = high
        repeat(SEARCH_STEPS) {
            val mid = (l + h) / 2
            if (fits(mid)) l = mid else h = mid
        }
        return l
    }

    /** 字がどれも重ならず、キーの中に収まるか */
    private fun fits(width: Float, height: Float, key: KeyInk, p: Placement, space: Float): Boolean {
        // 字の外形を、キーの真ん中を 0 とした左・上・右・下の座標にする
        fun box(ink: Ink?, x: Float, y: Float) =
            ink?.let { floatArrayOf(x - p.scale * it.left, y - p.scale * it.top, x + p.scale * it.right, y + p.scale * it.bottom) }
        val boxes = listOfNotNull(
            box(key.center, 0f, 0f), box(key.left, -p.dx, 0f), box(key.up, 0f, -p.up), box(key.right, p.dx, 0f), box(key.down, 0f, p.down),
        )
        val s = space - TOLERANCE
        val inside = boxes.all { it[0] >= -width / 2 + s && it[1] >= -height / 2 + s && it[2] <= width / 2 - s && it[3] <= height / 2 - s }
        return inside && boxes.indices.all { i ->
            (i + 1 until boxes.size).all { j ->
                val a = boxes[i]
                val b = boxes[j]
                a[2] + s <= b[0] || b[2] + s <= a[0] || a[3] + s <= b[1] || b[3] + s <= a[1]
            }
        }
    }

    /** 真ん中の字だけを出すとき、[inks] のどれもキーからはみ出さないように縮める倍率 (1 以下。収まっていれば 1) */
    fun centerScale(width: Float, height: Float, inks: List<Ink>, space: Float): Float = inks.fold(1f) { scale, ink ->
        val w = max(abs(ink.left), abs(ink.right))
        val h = max(abs(ink.top), abs(ink.bottom))
        minOf(scale, if (w > 0f) (width / 2 - space) / w else 1f, if (h > 0f) (height / 2 - space) / h else 1f)
    }.coerceAtLeast(0f)
}
