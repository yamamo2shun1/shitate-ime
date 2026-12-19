package app.shitate.ime.keyboard

import kotlin.math.min

/**
 * 画面のキーボードを画面の大きさに合わせる計算 (Android に依存しない。単体テストで確かめる)。
 *
 * - 広い画面 (横画面・折りたたみを開いたとき。幅 [WIDE_MIN_DP] 以上) では、キーボードの幅を縦持ちのスマートフォンくらい
 *   ([MAX_WIDTH_DP] まで) にする ([contentWidth])。どちらに寄せるかは [KeyboardSide]。反対の側には候補などの欄を出す
 * - 縦の空きが少ない画面 (スマートフォンの横画面) では、キーボードの段の高さが画面の高さの [MAX_HEIGHT_FRACTION] を超えないように
 *   低くする ([heightFit])。設定の「高さ」はその上に掛ける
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
}
