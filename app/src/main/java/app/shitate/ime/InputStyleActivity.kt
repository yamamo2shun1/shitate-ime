package app.shitate.ime

import android.os.Bundle
import android.view.MenuItem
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
        val ui = SettingsUi(this)
        val (scroll, root) = ui.page()

        /** 見出しと、選ぶもの ([options] の名前と、選んだときにいまの形をどう変えるか) と説明 */
        fun group(title: Int, description: Int, options: List<Pair<String, (InputStyle) -> InputStyle>>, selected: Int) {
            ui.header(root, getString(title))
            val g = ui.group(root)
            ui.choiceRows(g, options.map { it.first }, selected) { i ->
                style = options[i].second(style)
                InputStyleStore.save(this, style)
            }
            ui.note(root, getString(description))
        }

        ui.note(root, getString(R.string.style_note), top = 4)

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

        setContentView(scroll)
        actionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
