package app.shitate.ime

import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import app.shitate.ime.romaji.InputStyle

/**
 * かな入力で打つ句読点・数字・記号・スペースの形 ([InputStyleStore]) を選ぶ画面。
 * 選んだらすぐ保存する。IME は次に入力欄を選んだときから使う。
 */
class InputStyleActivity : ThemedActivity() {

    private var style = InputStyle()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        style = InputStyleStore.load(this)
        val pad = dp(16)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        /** 見出しと、選ぶもの ([options] の名前と、選んだときにいまの形をどう変えるか) と説明 */
        fun group(title: Int, description: Int, options: List<Pair<String, (InputStyle) -> InputStyle>>, selected: Int) {
            root.addView(TextView(this).apply {
                text = getString(title)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(dp(4), pad / 2, dp(4), 0)
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            root.addView(RadioGroup(this).apply {
                options.forEachIndexed { i, (label, change) ->
                    addView(RadioButton(this@InputStyleActivity).apply {
                        id = View.generateViewId()
                        text = label
                        // 押し間違えないよう、1 行を指で押しやすい高さにする
                        minimumHeight = (48 * resources.displayMetrics.density).toInt()
                        isChecked = i == selected
                        setOnClickListener {
                            style = change(style)
                            InputStyleStore.save(this@InputStyleActivity, style)
                        }
                    })
                }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            root.addView(TextView(this).apply {
                text = getString(description)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(4), 0, dp(4), pad)
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.style_note)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(4), 0, dp(4), pad / 2)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val half = getString(R.string.style_half)
        val full = getString(R.string.style_full)
        group(
            R.string.style_punctuation, R.string.style_punctuation_desc,
            InputStyle.Punctuation.entries.map { p -> p.label to { s: InputStyle -> s.copy(punctuation = p) } },
            style.punctuation.ordinal,
        )
        group(
            R.string.style_digits, R.string.style_digits_desc,
            listOf("$half (123)" to { s: InputStyle -> s.copy(fullWidthDigits = false) }, "$full (１２３)" to { s: InputStyle -> s.copy(fullWidthDigits = true) }),
            if (style.fullWidthDigits) 1 else 0,
        )
        group(
            R.string.style_symbols, R.string.style_symbols_desc,
            listOf("$half (@#)" to { s: InputStyle -> s.copy(fullWidthSymbols = false) }, "$full (＠＃)" to { s: InputStyle -> s.copy(fullWidthSymbols = true) }),
            if (style.fullWidthSymbols) 1 else 0,
        )
        group(
            R.string.style_space, R.string.style_space_desc,
            listOf(half to { s: InputStyle -> s.copy(fullWidthSpace = false) }, full to { s: InputStyle -> s.copy(fullWidthSpace = true) }),
            if (style.fullWidthSpace) 1 else 0,
        )

        setContentView(ScrollView(this).apply {
            addView(root)
            // 画面の上下のシステムバーに重ならないようにする (Android 15 以降は端まで描く)
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars())
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                }
                insets
            }
        })
        actionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
