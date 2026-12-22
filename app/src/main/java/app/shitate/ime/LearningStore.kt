package app.shitate.ime

import android.content.Context
import android.util.Log
import app.shitate.ime.conversion.Learning

/**
 * 変換の学習 ([Learning]) を、アプリの中のファイル (filesDir/learning.tsv) に保存して読み出す。
 * IME と設定の画面は同じプロセスのメインスレッドで動くので、1 つの [Learning] を共有する。
 * 学習を使うか (既定は使う) は設定のトップで切り替える。
 */
object LearningStore {
    private const val FILE = "learning.tsv"
    private const val PREFS = "app_settings"
    private const val KEY_ENABLED = "learning"
    private const val TAG = "ShitateLearning"

    private var cached: Learning? = null
    private var dirty = false

    /** 学習を使うか (覚える・覚えた表記を前に出す)。既定は使う。元の設定が分からない間は使わない ([AppFiles.settingsKnown]) */
    fun isEnabled(context: Context): Boolean =
        AppFiles.settingsKnown(context) && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    /** 前の復元を元に戻し終えていなければ例外で、何も変えない */
    fun setEnabled(context: Context, on: Boolean) {
        AppFiles.editSettings(context).putBoolean(KEY_ENABLED, on).apply()
    }

    /**
     * 覚えた中身 (初めて使うときにファイルから読む。読めなければ空から始める)。
     * 前の復元を元に戻し終えていなくて読めないときは、その場かぎりの空を返し、次に使うときに読み直す
     */
    fun get(context: Context): Learning {
        cached?.let { return it }
        val l = try {
            val f = AppFiles.readable(context, FILE)
            if (f.exists()) Learning.parse(f.readText()) else Learning()
        } catch (e: Exception) {
            Log.w(TAG, "学習のファイルを読めませんでした: $e")
            if (AppFiles.pending(context)) return Learning()
            Learning()
        }
        cached = l
        return l
    }

    /** 覚えた中身が変わった (次の [save] で書く) */
    fun markDirty() {
        dirty = true
    }

    /** 変わっていれば保存する (別名で書いてから置き換える)。できなければ記録だけして、次の [save] でまた書く */
    fun save(context: Context) {
        val l = cached ?: return
        if (!dirty) return
        try {
            AppFiles.write(context, FILE, l.serialize())
            dirty = false
        } catch (e: Exception) {
            Log.w(TAG, "学習を保存できませんでした: $e")
        }
    }

    /** メモリの中身を [l] に差し替える (バックアップから戻し、ファイルを置き換えた後に呼ぶ) */
    fun replace(l: Learning) {
        cached = l
        dirty = false
    }

    /**
     * 覚えた中身から [action] で忘れる ([action] は忘れたら true)。忘れたら true (次の [save] で書く)。
     * 前の復元を元に戻し終えていなければ例外で、何も忘れない
     */
    fun forget(context: Context, action: (Learning) -> Boolean): Boolean {
        AppFiles.requireWritable(context)
        if (!action(get(context))) return false
        markDirty()
        return true
    }

    /** 覚えた中身をすべて消す (ファイルも消す)。できなければ例外で、何も消さない */
    fun clear(context: Context) {
        AppFiles.write(context, FILE, null)
        cached?.clear()
        dirty = false
    }
}
