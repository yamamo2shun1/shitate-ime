package app.shitate.ime

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import app.shitate.ime.backup.Backup
import app.shitate.ime.backup.RestoreTransaction
import java.io.File
import java.io.IOException

/**
 * 学習・ユーザー辞書・定型文・履歴・ユーザーの表のファイル (filesDir) を使うときの窓口。
 * バックアップの復元 ([RestoreTransaction]) を元に戻し終えていなければ先にやり直し、
 * それでも戻せない間は、読むときは元の中身を読ませ (どれが元の中身か分からなければ例外)、書くのと消すのは例外にする。
 * 設定 (app_settings) も、次の起動で元の値に戻すので、変えるのを断る ([editSettings])。
 */
object AppFiles {
    private const val TAG = "ShitateFiles"

    /** ディスクの操作 (単体テストで、読み取りなどの失敗を差し込めるように分ける) */
    internal var ops = RestoreTransaction.FileOps()

    private var transaction: RestoreTransaction? = null

    /** 初めて使うとき (起動したとき。[ShitateApp]) に、途中で終わった復元を元に戻す */
    fun restoreTransaction(context: Context): RestoreTransaction = transaction ?: run {
        val app = context.applicationContext ?: context
        RestoreTransaction(app.filesDir, PrefsSettings(app), ops).also {
            transaction = it
            it.start()
            if (it.pending) Log.w(TAG, "途中で終わった復元を元に戻せませんでした (次に使うときにやり直します)")
        }
    }

    /** 復元を元に戻し終えていないか (ここではやり直さない: 読めなかった理由を見分けるときに、読んだ後で戻ると見誤る) */
    fun pending(context: Context): Boolean = restoreTransaction(context).pending

    /**
     * いまの設定が元の値と分かっているか (先に、元に戻すのをやり直す)。
     * false の間は、復元の途中の新しい値かもしれないので、学習と履歴は切っているものとして扱う
     */
    fun settingsKnown(context: Context): Boolean = restoreTransaction(context).let { it.recover(); !it.settingsUnknown }

    /** 設定を変える。復元を元に戻し終えていなければ例外で、何も変えない */
    fun editSettings(context: Context): SharedPreferences.Editor {
        requireWritable(context)
        return settings(context).edit()
    }

    private fun settings(context: Context) = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    /** [name] を読むファイル (無いこともある)。元の中身か分からなければ例外 */
    fun readable(context: Context, name: String): File = restoreTransaction(context).readable(name)

    /**
     * [name] の中身。null は、無いと確かめられたときだけ。読めない・あるか確かめられないときは例外 ([label] は理由に出す名前)。
     * 呼ぶ側は、例外を空とみなして保存してはいけない (残っている元のファイルを消してしまう)
     */
    fun read(context: Context, name: String, label: String): String? {
        val f = readable(context, name)
        try {
            return if (ops.exists(f)) String(ops.read(f), Charsets.UTF_8) else null
        } catch (e: IOException) {
            throw IOException("${label}のファイルを読めません", e)
        }
    }

    /** 書いてよいか (復元を元に戻し終えているか) を確かめる。だめなら例外 */
    fun requireWritable(context: Context) = restoreTransaction(context).requireRecovered()

    /** [name] に [text] を書く (別名で書いてから置き換える)。null なら消す。できなければ例外で、前の中身が残る */
    fun write(context: Context, name: String, text: String?) {
        val f = restoreTransaction(context).writable(name)
        if (text == null) {
            try {
                ops.deleteIfPresent(f)
            } catch (e: IOException) {
                throw IOException("$name を消せませんでした", e)
            }
            return
        }
        val tmp = File(f.parentFile, f.name + ".tmp")
        try {
            tmp.writeText(text)
            ops.move(tmp, f)
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** 復元で置き換える設定: バックアップに入れる設定と、履歴の除外時刻 */
    private class PrefsSettings(private val context: Context) : RestoreTransaction.Settings {
        private val keys = Backup.SETTING_KEYS.keys + ClipHistoryStore.KEY_IGNORE_UP_TO

        private fun prefs() = settings(context)

        override fun current(): Map<String, Any> =
            prefs().all.mapNotNull { (k, v) -> if (k in keys && v != null) k to v else null }.toMap()

        override fun write(values: Map<String, Any>): Boolean {
            val ignoreUpTo = prefs().getLong(ClipHistoryStore.KEY_IGNORE_UP_TO, 0L)
            val e = prefs().edit()
            keys.forEach { e.remove(it) }
            for ((key, v) in values) when (v) {
                is Boolean -> e.putBoolean(key, v)
                is Int -> e.putInt(key, v)
                is Long -> e.putLong(key, v)
                is String -> e.putString(key, v)
            }
            // 除外時刻だけは戻さない: 元に戻すのを待つ間にパスワードなどの欄でコピーしたものを、後から拾わないように
            if (ignoreUpTo > (values[ClipHistoryStore.KEY_IGNORE_UP_TO] as? Long ?: 0L)) e.putLong(ClipHistoryStore.KEY_IGNORE_UP_TO, ignoreUpTo)
            return e.commit()
        }

        // 変えるものが無くても、前の保存ができていなければ commit がいまのメモリの値を書く
        override fun flush(): Boolean = prefs().edit().commit()
    }
}
