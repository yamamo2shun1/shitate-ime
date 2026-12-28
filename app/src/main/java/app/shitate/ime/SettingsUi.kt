package app.shitate.ime

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * アプリの画面 (設定・編集・ライセンスなど) の部品。Android の設定アプリのように、
 * 見出しの下に角丸のまとまり ([group]) を置き、その中に「題名 + 説明」の行を区切り線で並べる。
 * 色は colors.xml (Android 12 以降は端末の壁紙の色)。AndroidX を使わずに作る。
 */
class SettingsUi(private val activity: Activity) {
    private val density = activity.resources.displayMetrics.density

    fun dp(v: Int): Int = (v * density).toInt()

    fun color(id: Int): Int = activity.getColor(id)

    val textPrimary: ColorStateList = themeColor(android.R.attr.textColorPrimary)
    val textSecondary: ColorStateList = themeColor(android.R.attr.textColorSecondary)

    /**
     * 送れる画面と、その中に縦に積む入れ物。システムバーに重ならないようにする (Android 15 以降は端まで描く)。
     * 入れ物の左右と下には余白を付ける
     */
    fun page(): Pair<ScrollView, LinearLayout> {
        val root = column().apply { setPadding(dp(PAGE_PAD), 0, dp(PAGE_PAD), dp(24)) }
        val scroll = ScrollView(activity).apply {
            addView(root)
            applySystemBars(this)
        }
        return scroll to root
    }

    /** システムバーの分だけ内側に寄せる ([extra] はそれに足す余白) */
    fun applySystemBars(v: View, extra: Int = 0, withIme: Boolean = false) {
        v.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val types = WindowInsets.Type.systemBars() or (if (withIme) WindowInsets.Type.ime() else 0)
                val bars = insets.getInsets(types)
                view.setPadding(extra + bars.left, extra + bars.top, extra + bars.right, extra + bars.bottom)
            }
            insets
        }
    }

    fun column(): LinearLayout = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    /** まとまりの見出し (差し色の小さな字) */
    fun header(parent: LinearLayout, text: String) {
        parent.addView(TextView(activity).apply {
            this.text = text
            setTextColor(color(R.color.ui_accent))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = MEDIUM
            setPadding(dp(ROW_PAD), dp(24), dp(ROW_PAD), dp(8))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** 角丸のまとまり。行は [add] で足す (行の間に区切り線を入れる) */
    fun group(parent: LinearLayout): LinearLayout {
        val g = column().apply {
            background = rounded(color(R.color.ui_card), dp(CORNER).toFloat())
            clipToOutline = true
        }
        parent.addView(g, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return g
    }

    /** まとまりに行を足す。2 つ目からは前に区切り線を入れる */
    fun add(group: LinearLayout, row: View) {
        if (group.childCount > 0) {
            group.addView(View(activity).apply { setBackgroundColor(color(R.color.ui_divider)) },
                LinearLayout.LayoutParams(MATCH_PARENT, maxOf(1, dp(1) / 2)).apply { marginStart = dp(ROW_PAD) })
        }
        group.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /**
     * 「題名 + 説明」の行。[leading] は左に、[trailing] は右に置く。[onClick] があれば押せる (押すと波紋が出る)
     */
    fun row(
        group: LinearLayout,
        title: String,
        summary: String? = null,
        leading: View? = null,
        trailing: View? = null,
        titleColor: Int? = null,
        onClick: (() -> Unit)? = null,
    ): LinearLayout {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(ROW_PAD), dp(14), dp(ROW_PAD), dp(14))
            if (onClick != null) {
                background = themeDrawable(android.R.attr.selectableItemBackground)
                setOnClickListener { onClick() }
            }
        }
        if (leading != null) {
            row.addView(leading, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(16) })
        }
        val texts = column()
        texts.addView(TextView(activity).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            if (titleColor != null) setTextColor(titleColor) else setTextColor(textPrimary)
        })
        if (!summary.isNullOrEmpty()) {
            texts.addView(TextView(activity).apply {
                text = summary
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(textSecondary)
                setPadding(0, dp(2), 0, 0)
            })
        }
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (trailing != null) {
            row.addView(trailing, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(16) })
        }
        add(group, row)
        return row
    }

    /** 押すと別の画面を開く行 (右に ›) */
    fun navRow(group: LinearLayout, title: String, summary: String? = null, onClick: () -> Unit) {
        row(group, title, summary, trailing = TextView(activity).apply {
            text = "›"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTextColor(textSecondary)
        }, onClick = onClick)
    }

    /** 入り切りの行 (右にスイッチ)。行のどこを押しても切り替わる */
    fun switchRow(group: LinearLayout, title: String, summary: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
        val sw = Switch(activity).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }
        row(group, title, summary, trailing = sw) { sw.isChecked = !sw.isChecked }
    }

    /** 1 つを選ぶ行の組 (左にラジオボタン)。選んだら [onSelect] に何番目かを渡す */
    fun choiceRows(group: LinearLayout, labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        val radios = ArrayList<RadioButton>()
        labels.forEachIndexed { i, label ->
            val radio = RadioButton(activity).apply {
                isChecked = i == selected
                // 行で受ける (ラジオボタンだけを押しても行と同じに動く)
                isClickable = false
                isFocusable = false
                background = null
            }
            radios.add(radio)
            row(group, label, leading = radio) {
                if (!radio.isChecked) {
                    radios.forEachIndexed { j, r -> r.isChecked = j == i }
                    onSelect(i)
                }
            }
        }
    }

    /** まとまりの下に添える説明 (小さな字) */
    fun note(parent: LinearLayout, text: String, top: Int = 8): TextView {
        val v = TextView(activity).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(textSecondary)
            setPadding(dp(ROW_PAD), dp(top), dp(ROW_PAD), 0)
        }
        parent.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return v
    }

    /** 角丸のボタン。[filled] なら差し色で塗り、そうでなければ淡い差し色 */
    fun button(text: String, filled: Boolean = true, onClick: () -> Unit): TextView = TextView(activity).apply {
        this.text = text
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(20), dp(10), dp(20), dp(10))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = MEDIUM
        isClickable = true
        isFocusable = true
        setButtonStyle(this, filled)
        setOnClickListener { onClick() }
    }

    /** [button] の塗りを替える */
    fun setButtonStyle(v: TextView, filled: Boolean) {
        val bg = color(if (filled) R.color.ui_accent else R.color.ui_accent_container)
        val fg = color(if (filled) R.color.ui_on_accent else R.color.ui_on_accent_container)
        v.setTextColor(fg)
        val shape = rounded(bg, dp(100).toFloat())
        v.background = RippleDrawable(ColorStateList.valueOf((fg and 0x00FFFFFF) or 0x33000000), shape, null)
    }

    /** 押すとサイトのページを開くリンク (差し色の字に下線)。文は呼ぶ側で入れる */
    fun link(parent: LinearLayout, onClick: () -> Unit): TextView {
        val v = TextView(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(44)
            setPadding(dp(4), dp(10), dp(4), dp(10))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(color(R.color.ui_accent))
            typeface = MEDIUM
            paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
            background = themeDrawable(android.R.attr.selectableItemBackground)
            isFocusable = true
            setOnClickListener { onClick() }
        }
        parent.addView(v, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        return v
    }

    /** [url] をブラウザで開く (このアプリはインターネットにつながない)。ブラウザが無ければ案内を出す */
    fun openInBrowser(url: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.settings_no_browser, Toast.LENGTH_LONG).show()
        }
    }

    fun rounded(fill: Int, radius: Float): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius
    }

    private fun themeColor(attr: Int): ColorStateList {
        val a = activity.obtainStyledAttributes(intArrayOf(attr))
        try {
            return a.getColorStateList(0) ?: ColorStateList.valueOf(0xFF808080.toInt())
        } finally {
            a.recycle()
        }
    }

    private fun themeDrawable(attr: Int): Drawable? {
        val a = activity.obtainStyledAttributes(intArrayOf(attr))
        try {
            return a.getDrawable(0)
        } finally {
            a.recycle()
        }
    }

    companion object {
        /** 画面の左右の余白・行の左右の余白・まとまりの角の丸み (dp) */
        const val PAGE_PAD = 16
        const val ROW_PAD = 20
        const val CORNER = 24

        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}
