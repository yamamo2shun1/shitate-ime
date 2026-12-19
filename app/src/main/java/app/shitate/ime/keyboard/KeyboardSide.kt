package app.shitate.ime.keyboard

/**
 * 広い画面 ([KeyboardFit.contentWidth] で幅を抑えたとき) に、画面のキーボードを寄せる側。
 * 反対の側の空いたところには候補などの欄を出す
 */
enum class KeyboardSide(val key: String) {
    RIGHT("right"),
    LEFT("left");

    companion object {
        fun fromKey(key: String?): KeyboardSide = entries.firstOrNull { it.key == key } ?: RIGHT
    }
}
