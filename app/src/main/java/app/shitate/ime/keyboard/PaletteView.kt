package app.shitate.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * 記号・絵文字の一覧の画面。上にページの見出し (タブ)、真ん中に字の一覧、下に戻る・記号と絵文字の切り替え・⌫。
 * 記号の最初のページ (見出しが空のページ) には最近使った字を出す ([recent])。
 * 高さは 12 キーの画面と同じ ([height] で渡す)。
 */
@SuppressLint("ViewConstructor")
class PaletteView(
    context: Context,
    private val layout: KeyboardLayout,
    private val listener: Listener,
) : LinearLayout(context) {

    interface Listener {
        /** 字を選んだ */
        fun onPick(text: String)

        /** 文字のキーの画面に戻る */
        fun onBack()

        /** ⌫ */
        fun onBackspace()
    }

    var colors: FlickKeyboardView.Colors = FlickKeyboardView.Colors(0, 0, 0, 0, 0, 0, 0, 0)
    var vibrate: Boolean = true

    /** 押したときの音 (鳴らすかは [KeySound.enabled]) */
    var sound: KeySound? = null

    /** 最近使った字 (記号の最初のページに出す) */
    var recent: List<String> = emptyList()

    /** 一覧と見出しの高さ (下の段を除く) */
    var gridHeight: Int = 0

    /** 画面の下に空ける高さ (ナビゲーションバーの分と、その上の余白) */
    var bottomInset: Int = 0

    private var emoji = false
    private var page = 0
    private val density = resources.displayMetrics.density

    init {
        orientation = VERTICAL
    }

    /** 記号 ([showEmoji] = false) か絵文字の一覧を出す。記号は最近使った字のページから */
    fun show(showEmoji: Boolean) {
        emoji = showEmoji
        page = if (!emoji && recent.isEmpty() && pages().size > 1) 1 else 0
        rebuild()
    }

    private fun pages(): List<KeyboardLayout.Page> = if (emoji) layout.emoji else layout.symbols

    private fun items(p: KeyboardLayout.Page): List<String> =
        if (!emoji && p.items.isEmpty()) recent else p.items

    private fun rebuild() {
        removeAllViews()
        setBackgroundColor(colors.background)
        val tabHeight = dp(40)

        // 見出し (タブ)
        val tabs = LinearLayout(context).apply { orientation = HORIZONTAL }
        pages().forEachIndexed { i, p ->
            tabs.addView(TextView(context).apply {
                val color = if (i == page) colors.accentText else colors.text
                gravity = Gravity.CENTER
                setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                minWidth = dp(48)
                setPadding(dp(10), 0, dp(10), 0)
                if (!emoji && p.items.isEmpty()) {
                    // 最近使った字のページは、見出しの字 (🕐) のかわりに線の時計を描く (帯の 📋・⚙ と同じ線の印にそろえる)
                    contentDescription = "最近使った字"
                    val clock = LineIconDrawable(LineIconDrawable.Kind.CLOCK, color, dp(ICON_SIZE), dp(ICON_STROKE).toFloat())
                    background = if (i == page) LayerDrawable(arrayOf(rounded(colors.accent), clock)) else clock
                } else {
                    text = p.title
                    if (i == page) background = rounded(colors.accent)
                }
                setOnClickListener {
                    tap(this)
                    page = i
                    rebuild()
                }
            }, LayoutParams(WRAP_CONTENT, MATCH_PARENT).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) })
        }
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabs, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }, LayoutParams(MATCH_PARENT, tabHeight))

        // 字の一覧 (1 段に COLUMNS 個)
        val grid = LinearLayout(context).apply { orientation = VERTICAL }
        val list = pages().getOrNull(page)?.let { items(it) }.orEmpty()
        val cell = dp(if (emoji) 46 else 42)
        for (rowItems in list.chunked(COLUMNS)) {
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            for (i in 0 until COLUMNS) {
                val s = rowItems.getOrNull(i)
                row.addView(TextView(context).apply {
                    gravity = Gravity.CENTER
                    setTextColor(colors.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (emoji) 24f else 20f)
                    isSingleLine = true
                    if (s != null) {
                        text = s
                        setOnClickListener {
                            tap(this)
                            listener.onPick(s)
                        }
                    }
                }, LayoutParams(0, cell, 1f))
            }
            grid.addView(row, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        if (list.isEmpty()) {
            grid.addView(TextView(context).apply {
                text = "—"
                gravity = Gravity.CENTER
                setTextColor(colors.hint)
            }, LayoutParams(MATCH_PARENT, cell))
        }
        addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(grid, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }, LayoutParams(MATCH_PARENT, (gridHeight - tabHeight).coerceAtLeast(cell)))

        // 下の段: 戻る・記号・絵文字・⌫
        val bottom = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, 0, 0, bottomInset)
        }
        fun button(label: String, selected: Boolean, weight: Float, kind: KeySound.Kind = KeySound.Kind.STANDARD, onClick: () -> Unit) {
            bottom.addView(TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (selected) colors.accentText else colors.text)
                background = rounded(if (selected) colors.accent else colors.actionKey)
                setOnClickListener {
                    tap(this, kind)
                    onClick()
                }
            }, LayoutParams(0, dp(48), weight).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        button("あいう", false, 1.2f) { listener.onBack() }
        button("記号", !emoji, 1f) { if (emoji) show(false) }
        button("絵文字", emoji, 1f) { if (!emoji) show(true) }
        button("⌫", false, 1f, KeySound.Kind.DELETE) { listener.onBackspace() }
        addView(bottom, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun tap(v: View, kind: KeySound.Kind = KeySound.Kind.STANDARD) {
        if (vibrate) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        sound?.play(kind)
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = 6 * density
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    private companion object {
        /** 1 段に並べる字の数 */
        const val COLUMNS = 8

        /** 見出しの線の時計の大きさと線の太さ (dp。帯の 📋・⚙ と同じ) */
        const val ICON_SIZE = 20
        const val ICON_STROKE = 2
    }
}
