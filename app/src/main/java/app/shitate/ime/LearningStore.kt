package app.shitate.ime

import android.content.Context
import android.util.Log
import app.shitate.ime.conversion.Learning
import java.io.File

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

    private fun file(context: Context) = File(context.filesDir, FILE)

    /** 学習を使うか (覚える・覚えた表記を前に出す)。既定は使う */
    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply()
    }

    /** 覚えた中身 (初めて使うときにファイルから読む。読めなければ空から始める) */
    fun get(context: Context): Learning {
        cached?.let { return it }
        val f = file(context)
        val l = try {
            if (f.exists()) Learning.parse(f.readText()) else Learning()
        } catch (e: Exception) {
            Log.w(TAG, "学習のファイルを読めませんでした: $e")
            Learning()
        }
        cached = l
        return l
    }

    /** 覚えた中身が変わった (次の [save] で書く) */
    fun markDirty() {
        dirty = true
    }

    /** 変わっていれば保存する (別名で書いてから置き換える) */
    fun save(context: Context) {
        val l = cached ?: return
        if (!dirty) return
        try {
            val f = file(context)
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(l.serialize())
            if (!tmp.renameTo(f)) {
                f.delete()
                if (!tmp.renameTo(f)) throw java.io.IOException("置き換えられませんでした")
            }
            dirty = false
        } catch (e: Exception) {
            Log.w(TAG, "学習を保存できませんでした: $e")
        }
    }

    /** 覚えた中身を [l] に置き換えて保存する (バックアップから戻すとき) */
    fun replace(context: Context, l: Learning) {
        cached = l
        dirty = true
        save(context)
    }

    /** 覚えた中身をすべて消す (ファイルも消す) */
    fun clear(context: Context) {
        cached?.clear()
        dirty = false
        file(context).delete()
    }
}
