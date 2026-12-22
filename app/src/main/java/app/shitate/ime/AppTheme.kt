package app.shitate.ime

import android.content.Context
import android.content.res.Configuration

/**
 * アプリの画面 (設定・編集・ライセンス・動作確認) の明るさ。設定のトップで選び、アプリの中に保存する。
 * IME の候補の帯には使わない (端末の設定に従う)。
 */
enum class AppTheme(val key: String, val label: Int) {
    SYSTEM("system", R.string.theme_system),
    LIGHT("light", R.string.theme_light),
    DARK("dark", R.string.theme_dark);

    /** この明るさにするために上書きする構成。端末の設定に合わせるときは null */
    fun overrideConfiguration(): Configuration? = when (this) {
        SYSTEM -> null
        LIGHT -> Configuration().apply { uiMode = Configuration.UI_MODE_NIGHT_NO }
        DARK -> Configuration().apply { uiMode = Configuration.UI_MODE_NIGHT_YES }
    }

    companion object {
        private const val PREFS = "app_settings"
        private const val KEY = "theme"

        fun fromKey(key: String?): AppTheme = entries.firstOrNull { it.key == key } ?: SYSTEM

        fun load(context: Context): AppTheme =
            fromKey(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

        /** 前の復元を元に戻し終えていなければ例外で、何も変えない */
        fun save(context: Context, theme: AppTheme) {
            AppFiles.editSettings(context).putString(KEY, theme.key).apply()
        }
    }
}
