package app.shitate.ime.keyboard

import android.content.Context

/**
 * 画面のキーボードの設定 (アプリの設定 SharedPreferences に保存する): 押していないキーの字の出し方、押したキーの上下左右の字の表示、キーの振動、最近使った記号。
 */
object KeyboardPrefs {
    private const val PREFS = "app_settings"
    private const val KEY_ALL_LABELS = "keyboard_all_labels"
    private const val KEY_PREVIEW = "keyboard_preview"
    private const val KEY_VIBRATE = "keyboard_vibrate"
    private const val KEY_RECENT = "keyboard_recent_symbols"

    /** 最近使った記号を覚える数 */
    const val MAX_RECENT = 32

    /** 保存するときの区切り (記号・絵文字に出てこない字) */
    private const val SEP = '\u0001'

    /** 押していないキーにも上下左右の字を出すか (既定は真ん中の字だけ) */
    fun allLabels(context: Context): Boolean = prefs(context).getBoolean(KEY_ALL_LABELS, false)

    fun setAllLabels(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ALL_LABELS, on).apply()
    }

    fun preview(context: Context): Boolean = prefs(context).getBoolean(KEY_PREVIEW, true)

    fun setPreview(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_PREVIEW, on).apply()
    }

    fun vibrate(context: Context): Boolean = prefs(context).getBoolean(KEY_VIBRATE, true)

    fun setVibrate(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_VIBRATE, on).apply()
    }

    /** 最近使った記号 (まだ無ければ [initial]) */
    fun recent(context: Context, initial: List<String>): List<String> {
        val s = prefs(context).getString(KEY_RECENT, null) ?: return initial
        return s.split(SEP).filter { it.isNotEmpty() }
    }

    /** [text] を最近使った記号の先頭に足す */
    fun addRecent(context: Context, text: String, initial: List<String>) {
        val list = pushRecent(recent(context, initial), text)
        prefs(context).edit().putString(KEY_RECENT, list.joinToString(SEP.toString())).apply()
    }

    /** [list] の先頭に [text] を移し、[MAX_RECENT] 個までにする */
    fun pushRecent(list: List<String>, text: String): List<String> =
        (listOf(text) + list.filter { it != text }).take(MAX_RECENT)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
