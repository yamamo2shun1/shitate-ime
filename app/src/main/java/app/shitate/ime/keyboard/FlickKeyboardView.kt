package app.shitate.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.PopupWindow

/**
 * 12 キーのフリックの画面 (5 列 × 4 段)。真ん中の 3 列が文字のキー ([KeyboardLayout.FlickKey])、
 * 左右の列が動作のキー ([ActionKey])。
 *
 * ```
 * ↶   | あ か さ | ⌫
 * ◀   | た な は | ▶
 * 記号 | ま や ら | 空白・変換
 * あa1 | ゛ わ 、 | ↵
 * ```
 *
 * ↵ は幅を広げられる ([enterScale])。広げた分だけ、左隣の文字のキー (「、」など) を狭くする。
 *
 * キーを押したら [Listener] に知らせる (文字のキーはフリックの向きも)。⌫・◀・▶ は押し続けると繰り返す。
 * ふだんはキーの真ん中の字だけを出す (英字の面はキーの英字をまとめて出す)。[keyLabels] で選べば上下左右の字も小さく添える
 * (キーが低い・端末の字が大きいなどで収まらなければ、縮めるか、出さない。[KeyboardFit.placeLabels])。
 * ↶・⌫・↵ は、字のかわりに図 ([KeyIcon]) を描く。
 * 押している間はキーの色を変え、
 * [showPreview] なら押したキーの上下左右にフリックで入る字を十字に出して、いまの向きのマスの色を変える
 * (一番上の段の上のマスはキーボードの外に出るので、IME の窓の上に重ねる小窓 [PopupWindow] に描く)。
 * [vibrate] なら押したときに端末のキーの振動を使う。
 */
@SuppressLint("ViewConstructor")
class FlickKeyboardView(context: Context, private val listener: Listener) : View(context) {

    /** 動作のキー */
    enum class ActionKey { UNDO, LEFT, RIGHT, SYMBOLS, MODE, BACKSPACE, SPACE, ENTER }

    interface Listener {
        /** 文字のキーを離した ([dir] はフリックの向き) */
        fun onFlick(key: KeyboardLayout.FlickKey, dir: FlickDirection)

        /** 動作のキーを離した ([dir] はフリックの向き)。押し続けて繰り返すときは CENTER で何度も呼ぶ */
        fun onAction(key: ActionKey, dir: FlickDirection)
    }

    /** キーボードの色 */
    class Colors(val background: Int, val key: Int, val actionKey: Int, val pressed: Int, val text: Int, val hint: Int, val accent: Int, val accentText: Int)

    /** 動作のキーに出す字 (状態で変わる)。[hints] はフリックの向きとその字 (変換中の ◀ の下「縮」、▶ の上「伸」、↵ の上「部分」など) */
    class ActionLabels(
        val undo: String = "↶",
        val mode: String = "あa1",
        val space: String = "空白",
        val enter: String = "↵",
        val undoEnabled: Boolean = false,
        val hints: Map<ActionKey, Pair<FlickDirection, String>> = emptyMap(),
    )

    var colors: Colors = Colors(0, 0, 0, 0, 0, 0, 0, 0)
        set(value) { field = value; invalidate() }
    var keys: List<KeyboardLayout.FlickKey> = emptyList()
        set(value) { field = value; invalidate() }
    var labels: ActionLabels = ActionLabels()
        set(value) { field = value; invalidate() }

    /** 英字の大文字を出す (英字の面の「a/A」) */
    var upperCase: Boolean = false
        set(value) { field = value; invalidate() }

    /** キーに英字をまとめて出す (英字の面: a のキーに「abc」)。false ならキーの真ん中の字だけ */
    var groupLabels: Boolean = false
        set(value) { field = value; invalidate() }

    /** 押していないキーに小さく添える上下左右の字 ([KeyLabels.NONE] ならキーの真ん中の字だけ)。収まらないときは、NONE と同じに出す */
    var keyLabels: KeyLabels = KeyLabels.NONE
        set(value) { field = value; invalidate() }

    /** 「a/A」のキーに出す字 */
    var caseLabel: String = CASE_OFF
        set(value) { field = value; invalidate() }

    /** 「a/A」のキーを上に払ったときの字 (ずっと大文字を入れる・切る) */
    var caseUpLabel: String? = null
        set(value) { field = value; invalidate() }

    var showPreview: Boolean = true
    var vibrate: Boolean = true

    /** キーを押したときの音 (鳴らすかは [KeySound.enabled]) */
    var sound: KeySound? = null

    /** 画面の下に空ける高さ (ナビゲーションバーの分と、その上の余白)。ここを押してもキーにはならない */
    var bottomInset: Int = 0
        set(value) { if (field != value) { field = value; requestLayout() } }

    private val density = resources.displayMetrics.density
    /** 1 段の標準の高さ (Gboard のキーと同じくらい。低いと上下のキーを押し間違えやすい) */
    private val baseRowHeight = ROW_DP * density
    private var rowHeight = baseRowHeight.toInt()

    /** キーボードの高さの倍率 (設定の「キーボードの高さ」。1 が標準) */
    var heightScale: Float = 1f
        set(value) {
            if (field == value) return
            field = value
            rowHeight = (baseRowHeight * value).toInt()
            requestLayout()
            invalidate()
        }

    /** ↵ の幅の倍率 (設定の「↵ の幅」。1 が標準で、上の ⌫ などと同じ幅)。広げた分だけ左隣のキーを狭くする */
    var enterScale: Float = 1f
        set(value) { if (field != value) { field = value; invalidate() } }

    private val gap = 3 * density
    private val radius = 6 * density
    private val flickThreshold = 22 * density

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    /** 動作のキーの図 ([KeyIcon]) を描く筆 */
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val iconPath = Path()

    /** 字の外形を測る筆 (左の端から測るので、真ん中揃えの [textPaint] と分ける) */
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val inkRect = Rect()
    private var faceFit: FaceFit? = null

    /** 押しているキー (列・段) と、押したところ */
    private var pressedCol = -1
    private var pressedRow = -1
    private var pointerId = -1
    private var downX = 0f
    private var downY = 0f
    private var direction = FlickDirection.CENTER
    private var repeating = false

    /** 押したキーの上下左右の字の十字 */
    private val crossView = CrossView()
    private val crossPopup = PopupWindow(crossView).apply {
        isTouchable = false
        isFocusable = false
        isClippingEnabled = false
        animationStyle = 0
        setBackgroundDrawable(null)
    }
    private val windowOffset = IntArray(2)

    private val handler = Handler(Looper.getMainLooper())
    private val repeat = object : Runnable {
        override fun run() {
            val key = actionAt(pressedCol, pressedRow) ?: return
            repeating = true
            listener.onAction(key, FlickDirection.CENTER)
            handler.postDelayed(this, REPEAT_INTERVAL)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), rowHeight * ROWS + bottomInset)
    }

    // ---- 配置 ----

    /** [row] の段の、[col] の列の左端と右端 */
    private fun colBounds(col: Int, row: Int): Pair<Float, Float> = colBounds(width, col, if (row == ENTER_ROW) enterScale else 1f)

    private fun keyRect(col: Int, row: Int, out: RectF) {
        val (l, r) = colBounds(col, row)
        out.set(l + gap, row * rowHeight + gap, r - gap, (row + 1) * rowHeight - gap)
    }

    private fun hit(x: Float, y: Float): Pair<Int, Int>? {
        if (y < 0 || y >= rowHeight * ROWS || x < 0 || x >= width) return null
        val row = (y / rowHeight).toInt()
        val col = (0..4).firstOrNull { x < colBounds(it, row).second } ?: 4
        return col to row
    }

    private fun flickAt(col: Int, row: Int): KeyboardLayout.FlickKey? =
        if (col in 1..3) keys.getOrNull(row * 3 + col - 1) else null

    private fun actionAt(col: Int, row: Int): ActionKey? = when (col) {
        0 -> listOf(ActionKey.UNDO, ActionKey.LEFT, ActionKey.SYMBOLS, ActionKey.MODE)[row]
        4 -> listOf(ActionKey.BACKSPACE, ActionKey.RIGHT, ActionKey.SPACE, ActionKey.ENTER)[row]
        else -> null
    }

    // ---- 描画 ----

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(colors.background)
        for (row in 0 until ROWS) for (col in 0..4) drawKey(canvas, col, row)
    }

    private fun drawKey(canvas: Canvas, col: Int, row: Int) {
        keyRect(col, row, rect)
        val pressed = col == pressedCol && row == pressedRow
        val flick = flickAt(col, row)
        val action = actionAt(col, row)
        keyPaint.color = when {
            pressed -> colors.pressed
            action == ActionKey.ENTER -> colors.accent
            flick != null -> colors.key
            else -> colors.actionKey
        }
        canvas.drawRoundRect(rect, radius, radius, keyPaint)
        val label = keyLabel(col, row)
        val color = when {
            action == ActionKey.ENTER -> colors.accentText
            action == ActionKey.UNDO && !labels.undoEnabled -> colors.hint
            else -> colors.text
        }
        // 上下左右の字 (設定で選んだもの)。文字のキーは面でそろえ、動作のキーはキーごとに収める
        val cells = restCells(col, row)
        val side = cells?.let { if (flick != null) faceFit().of(flick).side else placeSides(rect.width(), rect.height(), listOf(keyInk(it, false))) }
        val scale = side?.scale ?: ownScale(label, flick)
        val icon = if (flick == null) KeyIcon.of(label) else null
        if (icon != null) drawIcon(canvas, icon, rect.centerX(), rect.centerY(), color, scale)
        else drawText(canvas, label, rect.centerX(), rect.centerY(), centerSp(label, flick != null), color, scale)
        // ↵ は地が差し色なので、薄い字の色では読めない
        if (side != null) drawSideLabels(canvas, cells, side, if (action == ActionKey.ENTER) colors.accentText else colors.hint)
    }

    /** 上下左右の字を小さく添える (字の無い向きは出さない) */
    private fun drawSideLabels(canvas: Canvas, cells: Array<String?>, p: KeyboardFit.Placement, color: Int) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        cells[1]?.let { drawText(canvas, it, cx - p.dx, cy, SIDE_SP, color, p.scale) }
        cells[2]?.let { drawText(canvas, it, cx, cy - p.up, SIDE_SP, color, p.scale) }
        cells[3]?.let { drawText(canvas, it, cx + p.dx, cy, SIDE_SP, color, p.scale) }
        cells[4]?.let { drawText(canvas, it, cx, cy + p.down, SIDE_SP, color, p.scale) }
    }

    // ---- 字の大きさ ----

    /** 文字のキーの字の収め方。[side] は上下左右の字の置き方 (出さないなら null)、[center] は真ん中の字だけを出すときの倍率 */
    private class KeyFit(val side: KeyboardFit.Placement?, val center: Float) {
        /** 真ん中の字の倍率。上下左右の字を添えないキーも、添えるキーとそろえる */
        val scale: Float get() = side?.scale ?: center
    }

    /**
     * 面の文字のキーの字の収め方。[all] は面の全部のキーで同じもの、[narrow] は ↵ を広げた分だけ狭くした [narrowKey] のもの
     * (狭いキーに合わせて、ほかのキーの字まで縮めないように分ける)。
     * [keys]・[width]・[height]・[grouped]・[shown]・[enterScale] は計算したときのもの
     */
    private class FaceFit(
        val keys: List<KeyboardLayout.FlickKey>, val width: Float, val height: Float, val grouped: Boolean, val shown: KeyLabels, val enterScale: Float,
        val all: KeyFit, val narrowKey: KeyboardLayout.FlickKey?, val narrow: KeyFit,
    ) {
        fun of(key: KeyboardLayout.FlickKey): KeyFit = if (key === narrowKey) narrow else all
    }

    /** いまの面とキーの大きさでの収め方 (変わったときだけ計算し直す)。大文字・小文字の切り替えで字の大きさが変わらないように、両方で測る */
    private fun faceFit(): FaceFit {
        val w = width / UNITS * CENTER - gap * 2
        val h = rowHeight - gap * 2
        faceFit?.let { if (it.keys === keys && it.width == w && it.height == h && it.grouped == groupLabels && it.shown == keyLabels && it.enterScale == enterScale) return it }
        val normal = keys.filter { it.special != "dakuten" }
        fun inks(k: KeyboardLayout.FlickKey): KeyboardFit.KeyInk {
            fun side(dir: FlickDirection) = keyLabels.side(k, dir)?.let { sideInk(cases(it)) }
            return if (k.special == "case") KeyboardFit.KeyInk(centerInk(CASE_LABELS, true), up = if (keyLabels == KeyLabels.ALL) sideInk(CASE_UP_LABELS) else null)
            else KeyboardFit.KeyInk(
                centerInk(cases(if (groupLabels && keyLabels.hidesAny(k)) grouped(k) else k.center), true),
                side(FlickDirection.LEFT), side(FlickDirection.UP), side(FlickDirection.RIGHT), side(FlickDirection.DOWN),
            )
        }
        fun center(k: KeyboardLayout.FlickKey) =
            centerInk(if (k.special == "case") CASE_LABELS else cases(if (groupLabels) grouped(k) else k.center), true)
        val all = KeyFit(
            if (keyLabels == KeyLabels.NONE) null else placeSides(w, h, normal.map(::inks)),
            KeyboardFit.centerScale(w, h, normal.map(::center), density),
        )
        val narrowKey = if (enterScale > 1f) flickAt(3, ENTER_ROW) else null
        val narrow = if (narrowKey == null) all else {
            val nw = colBounds(3, ENTER_ROW).let { (l, r) -> r - l } - gap * 2
            KeyFit(
                all.side?.let { KeyboardFit.placeNarrow(nw, h, inks(narrowKey), it, minSideScale(), density) },
                minOf(all.scale, KeyboardFit.centerScale(nw, h, listOf(center(narrowKey)), density)),
            )
        }
        return FaceFit(keys, w, h, groupLabels, keyLabels, enterScale, all, narrowKey, narrow).also { faceFit = it }
    }

    private fun placeSides(w: Float, h: Float, inks: List<KeyboardFit.KeyInk>): KeyboardFit.Placement? =
        KeyboardFit.placeLabels(w, h, inks, minSideScale(), density)

    /** 上下左右の字を縮める倍率の下限 */
    private fun minSideScale(): Float = MIN_SIDE_DP * density / px(SIDE_SP)

    /** 上下左右の字を添えないキーの、真ん中の字の倍率 ([rect] のキー) */
    private fun ownScale(label: String, flick: KeyboardLayout.FlickKey?): Float {
        if (flick != null && flick.special != "dakuten") return faceFit().of(flick).scale
        val own = KeyboardFit.centerScale(rect.width(), rect.height(), listOf(centerInk(listOf(label), flick != null)), density)
        return if (flick == null) own else minOf(own, faceFit().all.scale)
    }

    /** 十字の字 ([crossCells]) の外形 */
    private fun keyInk(cells: Array<String?>, letter: Boolean): KeyboardFit.KeyInk {
        fun side(i: Int) = cells[i]?.let { sideInk(listOf(it)) }
        return KeyboardFit.KeyInk(centerInk(listOf(cells[0].orEmpty()), letter), side(1), side(2), side(3), side(4))
    }

    /** 真ん中の字の大きさ (sp)。[letter] は文字のキーか */
    private fun centerSp(label: String, letter: Boolean): Float =
        if (letter) (if (label.length > 2) 17f else 22f) else (if (label.length > 2) 13f else ACTION_SP)

    private fun centerInk(texts: List<String>, letter: Boolean) =
        texts.map { (if (letter) null else KeyIcon.of(it)?.ink(iconUnit())) ?: ink(it, centerSp(it, letter)) }.reduce { a, b -> a.union(b) }

    private fun sideInk(texts: List<String>) = texts.map { ink(it, SIDE_SP) }.reduce { a, b -> a.union(b) }

    /** [drawText] で描いたときの外形 */
    private fun ink(s: String, sp: Float): KeyboardFit.Ink {
        inkPaint.textSize = px(sp)
        inkPaint.getTextBounds(s, 0, s.length, inkRect)
        val x = inkPaint.measureText(s) / 2
        val y = baseline(inkPaint)
        return KeyboardFit.Ink(x - inkRect.left, -(y + inkRect.top), inkRect.right - x, y + inkRect.bottom)
    }

    /** 小文字と大文字 (英字でなければそのまま) */
    private fun cases(s: String): List<String> = if (isLower(s)) listOf(s, s.uppercase()) else listOf(s)

    /** キーの字をまとめたもの (「abc」) */
    private fun grouped(flick: KeyboardLayout.FlickKey): String =
        listOfNotNull(flick.center, flick.left, flick.up, flick.right).joinToString("")

    /** キーにふだん出す字 */
    private fun keyLabel(col: Int, row: Int): String {
        flickAt(col, row)?.let { flick ->
            return when {
                flick.special == "dakuten" -> "゛゜小"
                flick.special == "case" -> caseLabel
                groupLabels && (faceFit().of(flick).side == null || keyLabels.hidesAny(flick)) -> shown(grouped(flick))
                else -> shown(flick.center)
            }
        }
        return when (actionAt(col, row)) {
            ActionKey.UNDO -> labels.undo
            ActionKey.LEFT -> "◀"
            ActionKey.RIGHT -> "▶"
            ActionKey.SYMBOLS -> "記号"
            ActionKey.MODE -> labels.mode
            ActionKey.BACKSPACE -> "⌫"
            ActionKey.SPACE -> labels.space
            ActionKey.ENTER -> labels.enter
            null -> ""
        }
    }

    /**
     * 押したキーの十字に出す字 (真ん中・左・上・右・下の順。その向きに何も無ければ null)。
     * 真ん中のほかに 1 つも無ければ十字は出さない (null を返す)
     */
    private fun crossCells(col: Int, row: Int): Array<String?>? {
        val flick = flickAt(col, row)
        val cells: Array<String?> = when {
            flick == null -> {
                val action = actionAt(col, row) ?: return null
                val cells = arrayOf<String?>(keyLabel(col, row), null, null, null, null)
                labels.hints[action]?.let { (dir, text) -> cells[dir.ordinal] = text }
                cells
            }
            flick.special == "case" -> arrayOf(caseLabel, null, caseUpLabel, null, null)
            flick.special == "dakuten" -> arrayOf(keyLabel(col, row), null, flick.up, null, flick.down)
            else -> arrayOf(flick.center, flick.left, flick.up, flick.right, flick.down).map { it?.let(::shown) }.toTypedArray()
        }
        return if (cells.drop(1).all { it == null }) null else cells
    }

    /**
     * 押していないキーに出す字 ([crossCells] から、[keyLabels] で添えない字を除いたもの)。上下左右に添える字が無ければ null。
     * 「記号と数字だけ」では、入れる字ではないもの (「a/A」・動作のキーの上下左右の字) も添えない
     */
    private fun restCells(col: Int, row: Int): Array<String?>? {
        val flick = flickAt(col, row)
        if (keyLabels == KeyLabels.NONE || flick?.special == "dakuten") return null
        val cells = crossCells(col, row)
        if (cells == null || keyLabels == KeyLabels.ALL) return cells
        if (flick == null) return null
        for (dir in FlickDirection.entries) if (dir != FlickDirection.CENTER && keyLabels.side(flick, dir) == null) cells[dir.ordinal] = null
        return if (cells.drop(1).all { it == null }) null else cells
    }

    /** 押したキーの十字を出す (いまの向きのマスの色を変える)。キーを離したら [hideCross] */
    private fun showCross() {
        if (!showPreview || pressedCol < 0 || windowToken == null) return
        val cells = crossCells(pressedCol, pressedRow) ?: return
        keyRect(pressedCol, pressedRow, rect)
        crossView.set(cells, rect.width(), rect.height(), direction)
        val w = (rect.width() * 3 + gap * 4).toInt()
        val h = (rect.height() * 3 + gap * 4).toInt()
        // 十字の真ん中のマスを、押したキーにぴったり重ねる (座標は IME の窓の中)
        getLocationInWindow(windowOffset)
        val x = (windowOffset[0] + rect.left - rect.width() - gap * 2).toInt()
        val y = (windowOffset[1] + rect.top - rect.height() - gap * 2).toInt()
        if (crossPopup.isShowing) {
            crossPopup.update(x, y, w, h)
        } else {
            crossPopup.width = w
            crossPopup.height = h
            crossPopup.showAtLocation(this, Gravity.NO_GRAVITY, x, y)
        }
    }

    private fun hideCross() {
        if (crossPopup.isShowing) crossPopup.dismiss()
    }

    /** 十字: 3 × 3 のマスのうち、真ん中と上下左右の 5 つに字を出す */
    private inner class CrossView : View(context) {
        private var cells: Array<String?> = arrayOfNulls(5)
        private var cellW = 0f
        private var cellH = 0f
        private var selected = FlickDirection.CENTER
        private val r = RectF()

        fun set(cells: Array<String?>, w: Float, h: Float, dir: FlickDirection) {
            this.cells = cells
            cellW = w
            cellH = h
            selected = dir
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            FlickDirection.entries.forEachIndexed { i, dir ->
                val text = cells.getOrNull(i) ?: return@forEachIndexed
                val (c, rw) = when (dir) {
                    FlickDirection.CENTER -> 1 to 1
                    FlickDirection.LEFT -> 0 to 1
                    FlickDirection.UP -> 1 to 0
                    FlickDirection.RIGHT -> 2 to 1
                    FlickDirection.DOWN -> 1 to 2
                }
                val left = gap + c * (cellW + gap)
                val top = gap + rw * (cellH + gap)
                r.set(left, top, left + cellW, top + cellH)
                val on = dir == selected
                keyPaint.color = if (on) colors.accent else colors.pressed
                canvas.drawRoundRect(r, radius, radius, keyPaint)
                drawText(canvas, text, r.centerX(), r.centerY(), if (text.length > 2) 17f else 24f, if (on) colors.accentText else colors.text)
            }
        }
    }

    private fun isLower(s: String): Boolean = s.isNotEmpty() && s.all { it in 'a'..'z' }

    private fun shown(s: String): String = if (upperCase && isLower(s)) s.uppercase() else s

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, sp: Float, color: Int, scale: Float = 1f) {
        textPaint.color = color
        textPaint.textSize = px(sp) * scale
        canvas.drawText(s, x, y + baseline(textPaint), textPaint)
    }

    private fun drawIcon(canvas: Canvas, icon: KeyIcon, x: Float, y: Float, color: Int, scale: Float) {
        val unit = iconUnit() * scale
        iconPath.rewind()
        for (line in icon.lines) for (i in line.indices step 2) {
            val px = x + line[i] * unit
            val py = y + line[i + 1] * unit
            if (i == 0) iconPath.moveTo(px, py) else iconPath.lineTo(px, py)
        }
        iconPaint.color = color
        iconPaint.strokeWidth = icon.stroke * unit
        canvas.drawPath(iconPath, iconPaint)
    }

    /** [KeyIcon] の 1 単位の長さ (px)。端末の字の大きさに合わせて、隣のキーの字 (「空白」など) と同じ割合で変える */
    private fun iconUnit(): Float = px(ACTION_SP) / ACTION_SP

    private fun px(sp: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)

    /** 字を置く点から、字の下の線 (ベースライン) までの長さ */
    private fun baseline(paint: Paint): Float = paint.fontMetrics.let { -(it.ascent + it.descent) / 2 }

    // ---- タッチ ----

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // 前のキーを押したまま次のキーを押した (両手で速く打つ): 前のキーを、いまの位置で離したことにする
                if (pointerId >= 0) release()
                val i = event.actionIndex
                val (col, row) = hit(event.getX(i), event.getY(i)) ?: return true
                pointerId = event.getPointerId(i)
                pressedCol = col
                pressedRow = row
                downX = event.getX(i)
                downY = event.getY(i)
                direction = FlickDirection.CENTER
                repeating = false
                if (vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                // 押し続けると繰り返す。ただしフリックの動作があるとき (変換中の ◀▶ の「縮」「伸」) は、
                // フリックするつもりで押している間に動いてしまうので繰り返さない
                val action = actionAt(col, row)
                sound?.play(
                    when (action) {
                        ActionKey.BACKSPACE -> KeySound.Kind.DELETE
                        ActionKey.ENTER -> KeySound.Kind.RETURN
                        ActionKey.SPACE -> KeySound.Kind.SPACE
                        else -> KeySound.Kind.STANDARD
                    },
                )
                if (action in REPEATABLE && labels.hints[action] == null) handler.postDelayed(repeat, REPEAT_DELAY)
                invalidate()
                showCross()
            }
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(pointerId)
                if (i < 0) return true
                val d = FlickDirection.of(event.getX(i) - downX, event.getY(i) - downY, flickThreshold)
                if (d != direction) {
                    direction = d
                    // フリックしたら繰り返しはやめる (変換中の ◀▶ のフリックなど)
                    if (d != FlickDirection.CENTER) handler.removeCallbacks(repeat)
                    invalidate()
                    showCross()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pointerId) release()
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(repeat)
                clearPress()
            }
        }
        return true
    }

    /** 押しているキーを離す: 文字か動作を知らせる (押し続けて繰り返したキーは、離したときには知らせない) */
    private fun release() {
        handler.removeCallbacks(repeat)
        val col = pressedCol
        val row = pressedRow
        val dir = direction
        val repeated = repeating
        clearPress()
        if (col < 0) return
        flickAt(col, row)?.let { listener.onFlick(it, dir) }
        actionAt(col, row)?.let { if (!repeated) listener.onAction(it, dir) }
    }

    private fun clearPress() {
        hideCross()
        pressedCol = -1
        pressedRow = -1
        pointerId = -1
        direction = FlickDirection.CENTER
        repeating = false
        invalidate()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(repeat)
        hideCross()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val ROWS = 4
        private const val ROW_DP = 66

        /** 標準の高さ (倍率 1) のときの、段の高さの合計 (dp。ナビゲーションバーの分の余白は入れない) */
        const val STANDARD_ROWS_HEIGHT_DP = (ROW_DP * ROWS).toFloat()

        /** ↵ のある段 (一番下) */
        private const val ENTER_ROW = ROWS - 1

        /** 列の幅の比 (左右の列 : 真ん中の列) */
        private const val SIDE = 1.0f
        private const val CENTER = 1.3f
        private const val UNITS = SIDE * 2 + CENTER * 3

        /**
         * 幅 [totalWidth] のキーボードの、[col] の列の左端と右端 (左右の列は細め)。
         * 右の列を標準の [lastScale] 倍に広げ、その分だけ左隣の列を狭くする
         */
        fun colBounds(totalWidth: Int, col: Int, lastScale: Float = 1f): Pair<Float, Float> {
            val unit = totalWidth / UNITS
            fun left(c: Int): Float = when (c) {
                0 -> 0f
                4 -> totalWidth - unit * SIDE * lastScale
                5 -> totalWidth.toFloat()
                else -> unit * SIDE + unit * CENTER * (c - 1)
            }
            return left(col) to left(col + 1)
        }

        /** 幅 [totalWidth] のキーボードの、左右の列 (⌫ などの列) の幅 */
        fun sideColumnWidth(totalWidth: Int): Int = (totalWidth * SIDE / UNITS).toInt()

        /** 「a/A」のキーに出す字: 小文字・次の 1 字だけ大文字・ずっと大文字と、ずっと大文字を切る上フリックの字 */
        const val CASE_OFF = "a/A"
        const val CASE_ONCE = "A"
        const val CASE_LOCK = "A̲"
        const val CASE_UNLOCK = "a"
        private val CASE_LABELS = listOf(CASE_OFF, CASE_ONCE, CASE_LOCK)
        private val CASE_UP_LABELS = listOf(CASE_LOCK, CASE_UNLOCK)

        /** 動作のキーの字 (2 字まで) の大きさ (sp) */
        private const val ACTION_SP = 17f

        /** 上下左右に添える字の大きさ (sp) と、縮めるときの下限 (dp。これより小さいと読めない) */
        private const val SIDE_SP = 10f
        private const val MIN_SIDE_DP = 7f

        /** 押し続けて繰り返すまでの時間と、繰り返す間隔 (ms) */
        private const val REPEAT_DELAY = 400L
        private const val REPEAT_INTERVAL = 60L

        private val REPEATABLE = setOf(ActionKey.BACKSPACE, ActionKey.LEFT, ActionKey.RIGHT)
    }
}
