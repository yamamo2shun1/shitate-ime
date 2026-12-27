package app.shitate.ime

import android.content.Context
import android.util.Log
import app.shitate.ime.conversion.AiLearningData
import java.io.IOException

/**
 * AI 学習の中身 ([AiLearningData]) を、アプリの中のファイル (filesDir/ai_learning.txt) に保存して読み出す。
 * 育てるのはエンジンで、順番は [app.shitate.ime.engine.AiLearningSync] が守る。メインスレッドだけで使う。
 * 使うか (既定は使わない) は設定のトップで切り替える。切っても中身は残し、消すのは [clear] だけ。
 */
object AiLearningStore {
    private const val FILE = "ai_learning.txt"
    private const val PREFS = "app_settings"
    private const val KEY_ENABLED = "ai_learning"
    private const val TAG = "ShitateAiLearning"
    private const val LABEL = "AI 学習"

    private var cached: AiLearningData? = null

    /** ファイルを読めたか (無いと確かめられたときも)。読めていない間は使わず、保存もしない */
    private var read = false

    /** 前の読み取りに失敗したか (同じ記録を繰り返さない) */
    private var failed = false

    /** [cached] をファイルに書けていないか */
    private var dirty = false

    /** リセットと復元のたびに増える (IME がエンジンに入れ直すかを決めるのと、古い中身を書かないために使う) */
    var version = 0
        private set

    /** 書いた回数 (デバッグ版のログ用) */
    var writes = 0
        private set

    /** 設定の切り替えの値。既定は使わない。元の設定が分からない間は使わない ([AppFiles.settingsKnown]) */
    fun isOn(context: Context): Boolean =
        AppFiles.settingsKnown(context) && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    /** 使うか。変換の学習を使うときだけで、ファイルを読めない間は使わない */
    fun isEnabled(context: Context): Boolean = isOn(context) && LearningStore.isEnabled(context) && !unreadable(context)

    /** 前の復元を元に戻し終えていなければ例外で、何も変えない */
    fun setEnabled(context: Context, on: Boolean) {
        AppFiles.editSettings(context).putBoolean(KEY_ENABLED, on).apply()
    }

    private fun load(context: Context) {
        if (read) return
        try {
            cached = AppFiles.read(context, FILE, LABEL)?.let { AiLearningData.parse(it) }
            read = true
            failed = false
        } catch (e: Exception) {
            if (!failed) Log.w(TAG, "AI 学習を読めませんでした: $e (${e.cause})")
            failed = true
        }
    }

    /** ファイルを読めないか、壊れているか (先に読み直す) */
    fun unreadable(context: Context): Boolean {
        load(context)
        return !read
    }

    /** 中身 (まだ何も学んでいなければ null)。読めなければ例外 */
    fun require(context: Context): AiLearningData? {
        load(context)
        if (!read) throw IOException("${LABEL}のファイルを読めません")
        return cached
    }

    /** エンジンから取り出した [data] を保存する。できなければ記録だけして false (後の [flush] で書き直す) */
    fun save(context: Context, data: AiLearningData): Boolean {
        load(context)
        if (!read) return false
        cached = data
        dirty = true
        return flush(context)
    }

    /**
     * 書けていない中身があれば書く。残っていなければ true。
     * エンジンにもっと新しい変更があると、取り消した学習を書いてしまうので、[app.shitate.ime.engine.AiLearningSync] が確かめてから呼ぶ
     */
    fun flush(context: Context): Boolean {
        val d = cached
        if (!dirty || d == null) return true
        try {
            AppFiles.write(context, FILE, d.serialize())
            dirty = false
            writes++
        } catch (e: Exception) {
            Log.w(TAG, "AI 学習を保存できませんでした: $e")
        }
        return !dirty
    }

    /**
     * 書けていない中身があれば捨てる。次に使うときは、最後に書けたファイルを読み直す。
     * その中身が最新と確かめられないとき、取り消した学習を戻さないために使う
     */
    fun discardUnsaved() {
        if (!dirty) return
        cached = null
        read = false
        dirty = false
    }

    /** メモリの中身を [data] に差し替える (バックアップから戻し、ファイルを置き換えた後に呼ぶ) */
    fun replace(data: AiLearningData?) {
        cached = data
        read = true
        failed = false
        dirty = false
        version++
    }

    /** 学んだ中身をすべて消す (ファイルも消す)。できなければ例外で、何も消さない */
    fun clear(context: Context) {
        AppFiles.write(context, FILE, null)
        replace(null)
    }
}
