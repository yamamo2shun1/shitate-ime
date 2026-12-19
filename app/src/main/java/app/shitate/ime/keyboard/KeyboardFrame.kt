package app.shitate.ime.keyboard

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout

/**
 * 画面のキーボード (12 キー・記号と絵文字の一覧・クリップボード・候補の一覧) を重ねて入れる枠。
 * 広い画面では中身の幅を [KeyboardFit.contentWidth] にして [side] の側に寄せ、反対の側の空いたところに [sidePanel]
 * (候補などの欄。高さはキーボードと同じ) を出す。狭い画面では [sidePanel] を隠す。
 */
class KeyboardFrame(context: Context) : FrameLayout(context) {
    var side: KeyboardSide = KeyboardSide.RIGHT
        set(value) { if (field != value) { field = value; requestLayout() } }

    /** 広い画面で、キーボードの横の空いた側に出す欄 ([addView] で足してから入れる) */
    var sidePanel: View? = null

    /** いま広い画面で、[sidePanel] を出しているか (直前の [onMeasure] で決まる) */
    var wide: Boolean = false
        private set

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val total = MeasureSpec.getSize(widthMeasureSpec)
        val w = KeyboardFit.contentWidth(total, resources.displayMetrics.density)
        wide = w < total
        val keyboardSide = if (side == KeyboardSide.RIGHT) Gravity.END else Gravity.START
        val panelSide = if (side == KeyboardSide.RIGHT) Gravity.START else Gravity.END
        val panel = sidePanel
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams as LayoutParams
            if (child === panel) {
                // 高さは 0 で測らせ (枠の高さをキーボードの高さで決めるため)、下で枠の高さに測り直す
                lp.width = total - w
                lp.height = 0
                lp.gravity = panelSide or Gravity.TOP
                val v = if (wide) View.VISIBLE else View.GONE
                if (child.visibility != v) child.visibility = v
            } else {
                lp.width = w
                lp.gravity = keyboardSide or Gravity.TOP
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (panel != null && wide) {
            panel.measure(
                MeasureSpec.makeMeasureSpec(total - w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY),
            )
        }
    }
}
