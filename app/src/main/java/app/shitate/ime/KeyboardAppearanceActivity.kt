package app.shitate.ime

import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import app.shitate.ime.keyboard.CustomColors
import app.shitate.ime.keyboard.FlickDirection
import app.shitate.ime.keyboard.FlickKeyboardView
import app.shitate.ime.keyboard.KeyLabels
import app.shitate.ime.keyboard.KeyboardFit
import app.shitate.ime.keyboard.KeyboardLayout
import app.shitate.ime.keyboard.KeyboardPalette
import app.shitate.ime.keyboard.KeyboardPrefs
import app.shitate.ime.keyboard.KeyboardSide
import app.shitate.ime.keyboard.KeyboardTheme
import java.io.IOException

/**
 * 画面のキーボードの見た目: 配色 ([KeyboardTheme]、カスタムなら 5 色) と高さ、面ごとの上下左右の字 ([KeyLabels])、広い画面での置き場所 ([KeyboardSide])、候補の帯の字の大きさを選ぶ。
 * 上に実際のキーボードの見本を出し、選ぶたびに変える。選んだらすぐ保存し、IME は次に入力欄を選んだときから使う。
 * 標準・壁紙の色の見本は、アプリの画面のテーマではなく端末の明るい・暗い表示に合わせる (キーボードと同じ)。
 */
class KeyboardAppearanceActivity : ThemedActivity() {

    private lateinit var ui: SettingsUi
    private lateinit var preview: FlickKeyboardView
    private var layout: KeyboardLayout? = null
    private lateinit var customHeader: View
    private lateinit var customGroup: LinearLayout
    private lateinit var customNote: View
    private val swatches = HashMap<Int, View>()

    /** 選べる配色 (壁紙の色は Android 12 以降だけ) */
    private val themes = KeyboardTheme.entries.filter { it != KeyboardTheme.WALLPAPER || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = SettingsUi(this)

        // 見本: 実際の 12 キーのキーボード (押しても何もしない)。設定を送っても見えるように、送る部分の外に置く
        layout = try {
            assets.open(KeyboardLayout.ASSET).bufferedReader(Charsets.UTF_8).use { KeyboardLayout.parse(it.readText()) }
        } catch (e: IOException) {
            Log.w(TAG, "画面のキーボードの配置を読めませんでした: $e")
            null
        }
        preview = FlickKeyboardView(this, object : FlickKeyboardView.Listener {
            override fun onFlick(key: KeyboardLayout.FlickKey, dir: FlickDirection) = Unit
            override fun onAction(key: FlickKeyboardView.ActionKey, dir: FlickDirection) = Unit
        }).apply {
            caseUpLabel = FlickKeyboardView.CASE_LOCK
            showPreview = false
            vibrate = false
            bottomInset = ui.dp(8)
            background = null
        }
        showFace(KeyboardLayout.KANA)
        // 広い画面では、実際のキーボードと同じ幅までにする
        val screenWidth = resources.displayMetrics.widthPixels
        val previewWidth = KeyboardFit.contentWidth(screenWidth, resources.displayMetrics.density).let { if (it < screenWidth) it else MATCH_PARENT }
        val previewCard = ui.column().apply {
            background = ui.rounded(0, ui.dp(SettingsUi.CORNER).toFloat())
            clipToOutline = true
            addView(preview, LinearLayout.LayoutParams(previewWidth, WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }

        val (scroll, root) = ui.page()
        scroll.setOnApplyWindowInsetsListener(null)

        // 配色
        ui.header(root, getString(R.string.kb_theme))
        val current = KeyboardPrefs.theme(this)
        ui.choiceRows(ui.group(root), themes.map { getString(themeLabel(it)) }, themes.indexOf(current)) { i ->
            val t = themes[i]
            if (saveSetting { KeyboardPrefs.setTheme(this, t) }) refresh()
        }
        ui.note(root, getString(R.string.kb_theme_desc))

        // カスタムの色 (カスタムを選んでいるときだけ出す)
        val headerAt = root.childCount
        ui.header(root, getString(R.string.kb_custom))
        customHeader = root.getChildAt(headerAt)
        customGroup = ui.group(root)
        for ((i, label) in CUSTOM_LABELS.withIndex()) {
            val swatch = View(this)
            swatches[i] = swatch
            ui.row(customGroup, getString(label), trailing = swatch) { pickColor(i) }
            swatch.layoutParams = LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { marginStart = ui.dp(16) }
        }
        customNote = ui.note(root, getString(R.string.kb_custom_desc))

        // 高さ
        ui.header(root, getString(R.string.kb_height))
        val heightGroup = ui.group(root)
        val value = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(ui.textSecondary)
        }
        ui.row(heightGroup, getString(R.string.kb_height_title), trailing = value)
        val steps = (KeyboardPrefs.HEIGHT_MAX - KeyboardPrefs.HEIGHT_MIN) / KeyboardPrefs.HEIGHT_STEP
        val seek = SeekBar(this).apply {
            max = steps
            progress = (KeyboardPrefs.heightPercent(this@KeyboardAppearanceActivity) - KeyboardPrefs.HEIGHT_MIN) / KeyboardPrefs.HEIGHT_STEP
            setPadding(ui.dp(SettingsUi.ROW_PAD), ui.dp(4), ui.dp(SettingsUi.ROW_PAD), ui.dp(20))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        if (saveSetting { KeyboardPrefs.setHeightPercent(this@KeyboardAppearanceActivity, KeyboardPrefs.HEIGHT_MIN + p * KeyboardPrefs.HEIGHT_STEP) }) refresh()
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        heightGroup.addView(seek, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        heightValue = value
        ui.note(root, getString(R.string.kb_height_desc))

        // 面ごとの上下左右の字 (選んだら、見本をその面にする)
        ui.header(root, getString(R.string.kb_labels))
        val labelGroup = ui.group(root)
        for ((face, title) in LABEL_FACES) {
            val chosen = TextView(this).apply {
                text = getString(keyLabelsLabel(KeyboardPrefs.keyLabels(this@KeyboardAppearanceActivity, face)))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(ui.textSecondary)
            }
            ui.row(labelGroup, getString(title), trailing = chosen) { pickLabels(face, title, chosen) }
        }
        ui.note(root, getString(R.string.kb_labels_desc))

        // 広い画面での置き場所
        ui.header(root, getString(R.string.kb_side))
        val sides = KeyboardSide.entries
        ui.choiceRows(ui.group(root), sides.map { getString(sideLabel(it)) }, sides.indexOf(KeyboardPrefs.side(this))) { i ->
            saveSetting { KeyboardPrefs.setSide(this, sides[i]) }
        }
        ui.note(root, getString(R.string.kb_side_desc))

        // 候補の帯の字の大きさ (外付けキーボードのときの帯にも効く)
        ui.header(root, getString(R.string.kb_bar_text))
        val barGroup = ui.group(root)
        val barValue = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(ui.textSecondary)
        }
        ui.row(barGroup, getString(R.string.kb_bar_text_title), trailing = barValue)
        val barSeek = SeekBar(this).apply {
            max = (KeyboardPrefs.BAR_TEXT_MAX - KeyboardPrefs.BAR_TEXT_MIN) / KeyboardPrefs.BAR_TEXT_STEP
            progress = (KeyboardPrefs.barTextPercent(this@KeyboardAppearanceActivity) - KeyboardPrefs.BAR_TEXT_MIN) / KeyboardPrefs.BAR_TEXT_STEP
            setPadding(ui.dp(SettingsUi.ROW_PAD), ui.dp(4), ui.dp(SettingsUi.ROW_PAD), ui.dp(20))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        if (saveSetting { KeyboardPrefs.setBarTextPercent(this@KeyboardAppearanceActivity, KeyboardPrefs.BAR_TEXT_MIN + p * KeyboardPrefs.BAR_TEXT_STEP) }) refresh()
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        barGroup.addView(barSeek, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        barTextValue = barValue
        ui.note(root, getString(R.string.kb_bar_text_desc))

        // 見本を上に固定し、その下で設定を送る
        val screen = ui.column().apply {
            setPadding(ui.dp(SettingsUi.PAGE_PAD), ui.dp(8), ui.dp(SettingsUi.PAGE_PAD), 0)
            addView(previewCard, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        scroll.setPadding(0, 0, 0, 0)
        root.setPadding(0, 0, 0, ui.dp(24))
        ui.applySystemBars(screen, extra = 0)
        setContentView(screen)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        refresh()
    }

    private var heightValue: TextView? = null
    private var barTextValue: TextView? = null

    /** 見本を [face] の面 ([KeyboardLayout.KANA] など) にする */
    private fun showFace(face: String) {
        preview.keys = layout?.flick?.get(face).orEmpty()
        preview.groupLabels = face == KeyboardLayout.ALPHA
        preview.keyLabels = KeyboardPrefs.keyLabels(this, face)
        // かなの面の「あa1」の上: 数字の面へ (実際のキーボードと同じ)
        preview.labels = FlickKeyboardView.ActionLabels(
            hints = if (face == KeyboardLayout.KANA) mapOf(FlickKeyboardView.ActionKey.MODE to (FlickDirection.UP to getString(R.string.key_number_page))) else emptyMap(),
        )
    }

    /** [face] の面 (名前は [title]) の上下左右の字を選ぶ窓。選んだら保存し、行の右の [chosen] と見本に出す */
    private fun pickLabels(face: String, title: Int, chosen: TextView) {
        val options = KeyLabels.options(face)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(options.map { getString(keyLabelsLabel(it)) }.toTypedArray(), options.indexOf(KeyboardPrefs.keyLabels(this, face))) { dialog, i ->
                val saved = saveSetting { KeyboardPrefs.setKeyLabels(this, face, options[i]) }
                dialog.dismiss()
                if (saved) {
                    chosen.text = getString(keyLabelsLabel(options[i]))
                    showFace(face)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 見本・カスタムの色・高さの表示を、保存した設定に合わせる */
    private fun refresh() {
        val theme = KeyboardPrefs.theme(this)
        val colors = KeyboardPrefs.colors(this)
        preview.colors = colors
        (preview.parent as View).background = ui.rounded(colors.background, ui.dp(SettingsUi.CORNER).toFloat())
        val percent = KeyboardPrefs.heightPercent(this)
        // 縦の空きが少ない画面では、実際のキーボードと同じだけ低くする
        preview.heightScale = percent / 100f *
            KeyboardFit.heightFit(resources.configuration.screenHeightDp, FlickKeyboardView.STANDARD_ROWS_HEIGHT_DP)
        heightValue?.text = getString(R.string.kb_height_value, percent)
        barTextValue?.text = getString(R.string.kb_height_value, KeyboardPrefs.barTextPercent(this))

        val custom = theme == KeyboardTheme.CUSTOM
        for (v in listOf(customHeader, customGroup, customNote)) v.visibility = if (custom) View.VISIBLE else View.GONE
        val c = KeyboardPrefs.custom(this) ?: KeyboardPalette.toCustom(colors)
        val values = customValues(c)
        for ((i, v) in swatches) v.background = swatch(values[i])
    }

    private fun customValues(c: CustomColors) = listOf(c.background, c.key, c.actionKey, c.text, c.accent)

    private fun withValue(c: CustomColors, i: Int, color: Int): CustomColors = when (i) {
        0 -> c.copy(background = color)
        1 -> c.copy(key = color)
        2 -> c.copy(actionKey = color)
        3 -> c.copy(text = color)
        else -> c.copy(accent = color)
    }

    /** 色の見本の丸 (縁取り付き) */
    private fun swatch(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke(maxOf(1, ui.dp(1)), getColor(R.color.ui_divider))
    }

    /** カスタムの [i] 番目の色を選ぶ窓: 用意した色を押すか、「#RRGGBB」で入れる */
    private fun pickColor(i: Int) {
        val c = KeyboardPrefs.custom(this) ?: return
        var chosen = customValues(c)[i]
        val pad = ui.dp(20)
        val form = ui.column().apply { setPadding(pad, ui.dp(8), pad, 0) }
        val sample = View(this)
        val hex = EditText(this).apply {
            setText(KeyboardPalette.toHex(chosen))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            isSingleLine = true
        }
        fun show(color: Int) {
            chosen = color
            sample.background = ui.rounded(color, ui.dp(12).toFloat()).apply { setStroke(maxOf(1, ui.dp(1)), getColor(R.color.ui_divider)) }
        }
        show(chosen)
        hex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                KeyboardPalette.parseHex(s?.toString().orEmpty())?.let { show(it) }
            }
        })
        val grid = GridLayout(this).apply { columnCount = 6 }
        val cell = ui.dp(40)
        for (color in PRESET_COLORS) {
            grid.addView(View(this).apply {
                background = swatch(color)
                setOnClickListener { hex.setText(KeyboardPalette.toHex(color)) }
            }, GridLayout.LayoutParams().apply {
                width = cell
                height = cell
                setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            })
        }
        form.addView(grid, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ui.dp(12), 0, 0)
            addView(sample, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply { marginEnd = ui.dp(12) })
            addView(hex, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        form.addView(line, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val dialog = AlertDialog.Builder(this)
            .setTitle(CUSTOM_LABELS[i])
            .setView(form)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        // 読めない色のときは窓を閉じずに知らせる
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val color = KeyboardPalette.parseHex(hex.text.toString())
            if (color == null) {
                Toast.makeText(this, R.string.kb_color_invalid, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val saved = saveSetting { KeyboardPrefs.updateCustom(this) { withValue(it, i, color) } }
            dialog.dismiss()
            if (saved) refresh()
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun keyLabelsLabel(l: KeyLabels): Int = when (l) {
        KeyLabels.NONE -> R.string.kb_labels_none
        KeyLabels.SYMBOLS -> R.string.kb_labels_symbols
        KeyLabels.ALL -> R.string.kb_labels_all
    }

    private fun sideLabel(s: KeyboardSide): Int = when (s) {
        KeyboardSide.RIGHT -> R.string.kb_side_right
        KeyboardSide.LEFT -> R.string.kb_side_left
    }

    private fun themeLabel(t: KeyboardTheme): Int = when (t) {
        KeyboardTheme.STANDARD -> R.string.kb_theme_standard
        KeyboardTheme.WALLPAPER -> R.string.kb_theme_wallpaper
        KeyboardTheme.INK_GOLD -> R.string.kb_theme_ink_gold
        KeyboardTheme.LIGHT -> R.string.kb_theme_light
        KeyboardTheme.DARK -> R.string.kb_theme_dark
        KeyboardTheme.CUSTOM -> R.string.kb_theme_custom
    }

    private companion object {
        const val TAG = "ShitateSettings"

        /** 上下左右の字を選ぶ面と、その名前 */
        val LABEL_FACES = listOf(
            KeyboardLayout.KANA to R.string.kb_labels_kana,
            KeyboardLayout.ALPHA to R.string.kb_labels_alpha,
            KeyboardLayout.NUMBER to R.string.kb_labels_number,
        )

        /** カスタムで決める 5 色の名前 ([CustomColors] の順) */
        val CUSTOM_LABELS = listOf(
            R.string.kb_custom_background, R.string.kb_custom_key, R.string.kb_custom_action_key,
            R.string.kb_custom_text, R.string.kb_custom_accent,
        )

        /** 色を選ぶ窓に並べる色 */
        val PRESET_COLORS = listOf(
            0xFFFFFFFF, 0xFFF1F3F4, 0xFFE8EAED, 0xFFD3D6DB, 0xFFBDC1C6, 0xFF9AA0A6,
            0xFF5F6368, 0xFF3C4043, 0xFF2D2F31, 0xFF202124, 0xFF121212, 0xFF000000,
            0xFFEFEDEA, 0xFFA39E9A, 0xFF5A5553, 0xFF3E3A39, 0xFF2B2827, 0xFFF8B62D,
            0xFF1A73E8, 0xFF8AB4F8, 0xFF0B8043, 0xFF81C995, 0xFFD93025, 0xFFF28B82,
            0xFFE37400, 0xFFFDD663, 0xFF9334E6, 0xFFC58AF9, 0xFFD01884, 0xFFFF8BCB,
            0xFFFCE8E6, 0xFFE6F4EA, 0xFFE8F0FE, 0xFFFEF7E0, 0xFFF3E8FD, 0xFF174EA6,
        ).map { it.toInt() }
    }
}
