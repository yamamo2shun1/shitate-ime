package app.shitate.ime.keyboard

import android.content.Context
import android.view.ViewGroup

/**
 * 子を左から右へ並べ、入りきらなければ次の行へ折り返す (候補の一覧に使う)。
 * 各行は、余った幅を行の中の子に等しく分けて、行の右端までそろえる。
 */
class FlowLayout(context: Context) : ViewGroup(context) {

    /** 各行の子の数 (onMeasure で決め、onLayout で使う) */
    private val rows = ArrayList<Int>()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        rows.clear()
        var x = 0
        var count = 0
        var height = 0
        var rowHeight = 0
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), unspecified)
            val w = child.measuredWidth
            if (count > 0 && x + w > width) {
                rows.add(count)
                height += rowHeight
                x = 0
                count = 0
                rowHeight = 0
            }
            x += w
            count++
            rowHeight = maxOf(rowHeight, child.measuredHeight)
        }
        if (count > 0) {
            rows.add(count)
            height += rowHeight
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), height + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l - paddingLeft - paddingRight
        var index = 0
        var y = paddingTop
        for ((rowIndex, count) in rows.withIndex()) {
            var used = 0
            var rowHeight = 0
            for (i in index until index + count) {
                used += getChildAt(i).measuredWidth
                rowHeight = maxOf(rowHeight, getChildAt(i).measuredHeight)
            }
            // 最後の行は詰めたまま (少ない候補が横に間延びしないように)
            val extra = if (rowIndex < rows.size - 1) (width - used).coerceAtLeast(0) / count else 0
            var x = paddingLeft
            for (i in index until index + count) {
                val child = getChildAt(i)
                val w = child.measuredWidth + extra
                // 余りを足した幅で測り直して、文字を真ん中に置く
                if (extra > 0) {
                    child.measure(
                        MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(rowHeight, MeasureSpec.EXACTLY),
                    )
                }
                child.layout(x, y, x + w, y + rowHeight)
                x += w
            }
            y += rowHeight
            index += count
        }
    }
}
