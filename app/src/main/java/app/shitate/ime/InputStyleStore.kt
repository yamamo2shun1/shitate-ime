package app.shitate.ime

import android.content.Context
import app.shitate.ime.romaji.InputStyle

/** 句読点・数字・記号・スペースの形 ([InputStyle]) を、アプリの設定 (SharedPreferences) に保存して読み出す */
object InputStyleStore {
    private const val PREFS = "app_settings"
    private const val KEY_PUNCTUATION = "punctuation"
    private const val KEY_DIGITS = "full_width_digits"
    private const val KEY_SYMBOLS = "full_width_symbols"
    private const val KEY_SPACE = "full_width_space"

    fun load(context: Context): InputStyle {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return InputStyle(
            punctuation = InputStyle.Punctuation.fromKey(p.getString(KEY_PUNCTUATION, null)),
            fullWidthDigits = p.getBoolean(KEY_DIGITS, false),
            fullWidthSymbols = p.getBoolean(KEY_SYMBOLS, false),
            fullWidthSpace = p.getBoolean(KEY_SPACE, false),
        )
    }

    fun save(context: Context, style: InputStyle) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PUNCTUATION, style.punctuation.key)
            .putBoolean(KEY_DIGITS, style.fullWidthDigits)
            .putBoolean(KEY_SYMBOLS, style.fullWidthSymbols)
            .putBoolean(KEY_SPACE, style.fullWidthSpace)
            .apply()
    }
}
