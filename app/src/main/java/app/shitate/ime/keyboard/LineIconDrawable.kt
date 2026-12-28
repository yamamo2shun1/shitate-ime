package app.shitate.ime.keyboard

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * 線で描く印 (真ん中に [size] 四方で描く)。候補の帯のクリップボード (📋 のかわり) と歯車 (設定)、
 * 記号の一覧の「最近使った字」の見出しの時計 (🕐 のかわり)、ランチャーのアプリの一覧 (四角 4 つ)
 */
class LineIconDrawable(private val kind: Kind, color: Int, private val size: Int, stroke: Float) : Drawable() {
    enum class Kind { CLIPBOARD, GEAR, CLOCK, APPS }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val s = size.toFloat()
        path.reset()
        when (kind) {
            Kind.CLIPBOARD -> {
                // 板 (角丸) と、上のはさみ、中の 2 本の線
                val w = s * 0.72f
                val h = s * 0.86f
                val l = cx - w / 2
                val t = cy - h / 2 + s * 0.06f
                val r = s * 0.1f
                path.addRoundRect(l, t, l + w, t + h, r, r, Path.Direction.CW)
                val cw = w * 0.5f
                val ch = s * 0.16f
                path.addRoundRect(cx - cw / 2, t - ch / 2, cx + cw / 2, t + ch / 2, ch / 3, ch / 3, Path.Direction.CW)
                canvas.drawPath(path, paint)
                val x0 = l + w * 0.25f
                val x1 = l + w * 0.75f
                canvas.drawLine(x0, t + h * 0.42f, x1, t + h * 0.42f, paint)
                canvas.drawLine(x0, t + h * 0.66f, x1, t + h * 0.66f, paint)
            }
            Kind.GEAR -> {
                // 歯が 8 つの歯車の輪郭と、真ん中の穴
                val outer = s * 0.48f
                val inner = s * 0.36f
                val teeth = 8
                val step = (2 * Math.PI / teeth)
                for (i in 0 until teeth) {
                    val a = i * step
                    // 歯の先 (outer) を step の 40%、根元 (inner) を残りにする
                    val pts = listOf(
                        a - step * 0.30 to inner, a - step * 0.16 to outer,
                        a + step * 0.16 to outer, a + step * 0.30 to inner,
                    )
                    for ((j, pt) in pts.withIndex()) {
                        val x = cx + (pt.second * Math.cos(pt.first)).toFloat()
                        val y = cy + (pt.second * Math.sin(pt.first)).toFloat()
                        if (i == 0 && j == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                }
                path.close()
                canvas.drawPath(path, paint)
                canvas.drawCircle(cx, cy, s * 0.15f, paint)
            }
            Kind.CLOCK -> {
                // 文字盤の輪と、3 時を指す長針 (真上) と短針 (右)
                val r = s * 0.44f
                canvas.drawCircle(cx, cy, r, paint)
                canvas.drawLine(cx, cy, cx, cy - r * 0.62f, paint)
                canvas.drawLine(cx, cy, cx + r * 0.45f, cy, paint)
            }
            Kind.APPS -> {
                // 角の丸い四角を 2 × 2 に並べる
                val w = s * 0.34f
                val gap = s * 0.12f
                for (x in listOf(cx - gap - w, cx + gap)) for (y in listOf(cy - gap - w, cy + gap)) {
                    path.addRoundRect(x, y, x + w, y + w, s * 0.07f, s * 0.07f, Path.Direction.CW)
                }
                canvas.drawPath(path, paint)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
