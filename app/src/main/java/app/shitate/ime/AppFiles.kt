package app.shitate.ime

import android.content.Context
import android.util.Log
import app.shitate.ime.backup.Backup
import app.shitate.ime.backup.RestoreTransaction
import java.io.File

/**
 * 学習・ユーザー辞書・定型文・履歴・ユーザーの表のファイル (filesDir) を使うときの窓口。
 * バックアップの復元 ([RestoreTransaction]) を元に戻し終えていなければ先にやり直し、
 * それでも戻せない間は、読むときは元の中身を読ませ、書くのと消すのは例外にする。
 */
object AppFiles {
    private const val TAG = "ShitateFiles"

    private var transaction: RestoreTransaction? = null

    /** 初めて使うとき (起動したとき。[ShitateApp]) に、途中で終わった復元を元に戻す */
    fun restoreTransaction(context: Context): RestoreTransaction = transaction ?: run {
        val app = context.applicationContext ?: context
        RestoreTransaction(app.filesDir, PrefsSettings(app)).also {
            transaction = it
            it.start()
            if (it.pending) Log.w(TAG, "途中で終わった復元を元に戻せませんでした (次に使うときにやり直します)")
        }
    }

    /** [name] を読むファイル (無いこともある) */
    fun readable(context: Context, name: String): File = restoreTransaction(context).readable(name)

    /** 書いてよいか (復元を元に戻し終えているか) を確かめる。だめなら例外 */
    fun requireWritable(context: Context) = restoreTransaction(context).requireRecovered()

    /** [name] に [text] を書く (別名で書いてから置き換える)。null なら消す。できなければ例外で、前の中身が残る */
    fun write(context: Context, name: String, text: String?) {
        val f = restoreTransaction(context).writable(name)
        if (text == null) {
            if (f.exists() && !f.delete()) throw java.io.IOException("$name を消せませんでした")
            return
        }
        val tmp = File(f.parentFile, f.name + ".tmp")
        try {
            tmp.writeText(text)
            RestoreTransaction.replaceFile(tmp, f)
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** 復元で置き換える設定: バックアップに入れる設定と、履歴の除外時刻 */
    private class PrefsSettings(private val context: Context) : RestoreTransaction.Settings {
        private val keys = Backup.SETTING_KEYS.keys + ClipHistoryStore.KEY_IGNORE_UP_TO

        private fun prefs() = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

        override fun current(): Map<String, Any> =
            prefs().all.mapNotNull { (k, v) -> if (k in keys && v != null) k to v else null }.toMap()

        override fun write(values: Map<String, Any>): Boolean {
            val e = prefs().edit()
            keys.forEach { e.remove(it) }
            for ((key, v) in values) when (v) {
                is Boolean -> e.putBoolean(key, v)
                is Int -> e.putInt(key, v)
                is Long -> e.putLong(key, v)
                is String -> e.putString(key, v)
            }
            return e.commit()
        }

        // 変えるものが無くても、前の保存ができていなければ commit がいまのメモリの値を書く
        override fun flush(): Boolean = prefs().edit().commit()
    }
}
