package app.shitate.ime

import android.content.Context
import android.util.Log
import app.shitate.ime.launcher.LauncherRecent

/**
 * ランチャーで最近起動したアプリの順と、それを使うかの設定。メインスレッドで使う。
 * 端末ごとにアプリが違うので、順はバックアップに入れない (設定は入れる)
 */
object LauncherStore {
    const val FILE = "launcher_recent.txt"
    const val KEY_ENABLED = "launcher_recent"
    private const val TAG = "ShitateLauncher"
    private const val PREFS = "app_settings"

    private var cached: List<String>? = null

    /** 最近起動したアプリを前に出すか。既定は出す。元の設定が分からない間は出さず、覚えない ([AppFiles.settingsKnown]) */
    fun enabled(context: Context): Boolean =
        AppFiles.settingsKnown(context) && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    /** 前の復元を元に戻し終えていないか、切るときに順を消せなければ例外で、何も変えない */
    fun setEnabled(context: Context, on: Boolean) {
        val e = AppFiles.editSettings(context)
        // 切るときは、先に順を消す (消せないのに切れたように見せない。また入れたときに前の順が戻らないように)
        if (!on) {
            AppFiles.write(context, FILE, null)
            forgetCache()
        }
        e.putBoolean(KEY_ENABLED, on).apply()
    }

    /** 新しい順。使わない設定なら空。読めないときも空を返し、次に使うときに読み直す */
    fun recent(context: Context): List<String> = if (enabled(context)) load(context).orEmpty() else emptyList()

    /** [id] を起動した。[installed] はいま起動できるアプリ。読めないときは、元のファイルを上書きしないように何もしない */
    fun launched(context: Context, id: String, installed: Set<String>) {
        if (!enabled(context)) return
        val next = LauncherRecent.add(load(context) ?: return, id, installed)
        cached = next
        try {
            AppFiles.write(context, FILE, LauncherRecent.serialize(next))
        } catch (e: Exception) {
            // 無くても困らないので続ける。次に起動したときに、まとめて書く
            Log.w(TAG, "起動した順を保存できませんでした: $e")
        }
    }

    /** メモリの中身を捨てる (バックアップから戻し、順のファイルを消した後にも呼ぶ) */
    fun forgetCache() {
        cached = null
    }

    private fun load(context: Context): List<String>? = cached ?: try {
        AppFiles.read(context, FILE, "起動した順")?.let(LauncherRecent::parse).orEmpty().also { cached = it }
    } catch (e: Exception) {
        Log.w(TAG, "起動した順を読めませんでした: $e")
        null
    }
}
