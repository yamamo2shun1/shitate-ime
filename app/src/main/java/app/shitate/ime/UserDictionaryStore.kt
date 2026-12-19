package app.shitate.ime

import android.content.Context
import android.util.Log
import app.shitate.ime.conversion.UserDictionary
import java.io.File

/**
 * ユーザー辞書 ([UserDictionary]) を、アプリの中のファイル (filesDir/userdict.tsv) に保存して読み出す。
 * IME と設定の画面は同じプロセスのメインスレッドで動くので、1 つの [UserDictionary] を共有する。
 * 中身を変えたら [save] を呼ぶ。[version] が変わるので、IME は次の入力欄で変換エンジンに入れ直す。
 */
object UserDictionaryStore {
    private const val FILE = "userdict.tsv"
    private const val TAG = "ShitateUserDict"

    private var cached: UserDictionary? = null

    /** 中身が変わるたびに増える (IME がエンジンに入れ直すかを決めるのに使う) */
    var version = 0
        private set

    private fun file(context: Context) = File(context.filesDir, FILE)

    /** 辞書 (初めて使うときにファイルから読む。読めない行は飛ばす) */
    fun get(context: Context): UserDictionary {
        cached?.let { return it }
        val f = file(context)
        val d = try {
            if (f.exists()) UserDictionary.parse(f.readText()).also {
                if (it.errors.isNotEmpty()) Log.w(TAG, "ユーザー辞書の読めない行: ${it.errors}")
            }.dictionary else UserDictionary()
        } catch (e: Exception) {
            Log.w(TAG, "ユーザー辞書のファイルを読めませんでした: $e")
            UserDictionary()
        }
        cached = d
        return d
    }

    /** 中身を [d] に置き換えて保存する (バックアップから戻すとき)。できなければ例外 */
    fun replace(context: Context, d: UserDictionary) {
        cached = d
        save(context)
    }

    /** 保存する (別名で書いてから置き換える)。空ならファイルを消す。できなければ例外 */
    fun save(context: Context) {
        val d = cached ?: return
        version++
        val f = file(context)
        if (d.size == 0) {
            f.delete()
            return
        }
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(d.serialize())
        if (!tmp.renameTo(f)) {
            f.delete()
            if (!tmp.renameTo(f)) {
                tmp.delete()
                throw java.io.IOException("$FILE を保存できませんでした")
            }
        }
    }
}
